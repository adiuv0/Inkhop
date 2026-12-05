package com.linkbridgesupernote

import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.facebook.react.bridge.*
import com.linkbridge.protocol.SecureChannel
import com.linkbridge.storage.DeliveryStore
import com.linkbridge.storage.PairingStore
import java.nio.charset.StandardCharsets
import java.util.UUID
import org.json.JSONObject
import kotlin.math.ceil

/** All state and callbacks are confined to the main looper; each receive owns its session. */
class LinkBridgeProbeModule(private val context: ReactApplicationContext) :
    ReactContextBaseJavaModule(context) {
  private val main = Handler(Looper.getMainLooper())
  private val pairing = PairingStore(context)
  private val deliveries = DeliveryStore(context)
  private var session: ReceiveSession? = null

  override fun getName() = "LinkBridgeProbe"

  private fun onMain(promise: Promise, block: () -> Unit) {
    main.post {
      try { block() }
      catch (_: Exception) { promise.reject("linkbridge_failed", "Inkhop could not access Bluetooth or local storage. Check pairing and try again.") }
    }
  }

  @ReactMethod fun isPaired(promise: Promise) = onMain(promise) {
    promise.resolve(pairing.configured())
  }

  @ReactMethod fun savePairingCode(code: String, promise: Promise) = onMain(promise) {
    val secret = try { SecureChannel.parseCode(code) } catch (error: IllegalArgumentException) {
      promise.reject("invalid_pairing_code", error.message); return@onMain
    }
    session?.close("pairing_changed", "Pairing changed. Start receiving again.")
    pairing.save(secret)
    promise.resolve(true)
  }

  @ReactMethod fun readJournal(id: String, promise: Promise) = onMain(promise) {
    promise.resolve(deliveries.read(id))
  }

  @ReactMethod fun beginJournal(encoded: String, promise: Promise) = onMain(promise) {
    promise.resolve(deliveries.begin(encoded))
  }

  @ReactMethod fun completeJournal(id: String, promise: Promise) = onMain(promise) {
    promise.resolve(deliveries.complete(id))
  }

  @ReactMethod fun measureLabel(text: String, fontSize: Double, maxWidth: Double, promise: Promise) = onMain(promise) {
    require(fontSize in 10.0..100.0 && maxWidth in 100.0..10000.0)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = fontSize.toFloat() }
    val available = (maxWidth - fontSize * 2).toFloat()
    var label = text.take(1000)
    if (paint.measureText(label) > available) {
      while (label.isNotEmpty() && paint.measureText(label.trimEnd() + "…") > available) {
        label = label.substring(0, label.offsetByCodePoints(label.length, -1))
      }
      label = label.trimEnd() + "…"
    }
    promise.resolve(Arguments.createMap().apply {
      putString("label", label)
      putDouble("width", ceil(paint.measureText(label) + fontSize * 2))
      putDouble("height", ceil(maxOf(fontSize * 2, paint.fontMetrics.descent - paint.fontMetrics.ascent + fontSize)))
    })
  }

  @ReactMethod fun receiveItem(timeoutMs: Double, promise: Promise) = onMain(promise) {
    if (session != null) {
      promise.reject("bluetooth_busy", "An Inkhop receive is already running.")
      return@onMain
    }
    if (!pairing.configured()) {
      promise.reject("pairing_required", "Enter the pairing code shown by Inkhop on your phone.")
      return@onMain
    }
    val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    if (adapter == null || !adapter.isEnabled || adapter.bluetoothLeScanner == null) {
      promise.reject("bluetooth_unavailable", "Turn on Bluetooth on the Supernote.")
      return@onMain
    }
    val current = ReceiveSession(promise, pairing.load(), adapter.bluetoothLeScanner, timeoutMs.toLong().coerceIn(3000L, 45000L))
    session = current
    current.start()
  }

  @ReactMethod fun acknowledgeItem(id: String, promise: Promise) = onMain(promise) {
    val current = session
    if (current == null) promise.reject("ack_session_missing", "The secure phone connection has closed. Retry to resend confirmation.")
    else current.acknowledge(id, promise)
  }

  @ReactMethod fun cancelReceive(promise: Promise) = onMain(promise) {
    val existed = session != null
    session?.close("receive_cancelled", "Receiving was cancelled.")
    promise.resolve(existed)
  }

  override fun invalidate() {
    main.post { session?.close("module_closed", "Inkhop was closed.") }
    super.invalidate()
  }

  private inner class ReceiveSession(
      private var receive: Promise?,
      private val secret: ByteArray,
      private val scanner: BluetoothLeScanner,
      private val timeoutMs: Long,
  ) {
    private var gatt: BluetoothGatt? = null
    private var ack: Promise? = null
    private var timeout: Runnable? = null
    private var discoveryFallback: Runnable? = null
    private var discovered = false
    private var channel: SecureChannel? = null
    private var metadata: JSONObject? = null
    private var firstUrl: ByteArray? = null
    private var mtu = 23
    // Milliseconds from the start of the scan to each milestone. Durations only.
    private val startedAt = SystemClock.elapsedRealtime()
    private val marks = LinkedHashMap<String, Int>()

    private fun mark(name: String) {
      if (name !in marks) marks[name] = (SystemClock.elapsedRealtime() - startedAt).toInt()
    }

    /** Dispatch and identity-check even when an event was queued before close/retry. */
    private fun event(block: () -> Unit) {
      main.post {
        if (session !== this) return@post
        try { block() }
        catch (_: Exception) { close("secure_transfer_failed", "Secure transfer failed. Check that both devices use the same pairing code, then retry.") }
      }
    }

    private fun armTimeout(delay: Long, code: String, message: String) {
      timeout?.let(main::removeCallbacks)
      timeout = Runnable { if (session === this) close(code, message) }.also { main.postDelayed(it, delay) }
    }

    fun start() {
      try {
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SecureChannel.SERVICE))
            .setServiceData(ParcelUuid(SecureChannel.SERVICE), SecureChannel.pairingId(secret)).build()
        scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan)
        armTimeout(timeoutMs, "receive_timeout", "No matching phone was found. Open Inkhop on the paired phone and check that both apps are version 0.6 or newer.")
      } catch (_: Exception) { close("scan_failed", "Could not scan. Check Bluetooth permissions.") }
    }

    private val scan = object : ScanCallback() {
      override fun onScanResult(callbackType: Int, result: ScanResult) = event { connect(result) }
      override fun onBatchScanResults(results: MutableList<ScanResult>) = event { results.firstOrNull()?.let(::connect) }
      override fun onScanFailed(errorCode: Int) = event { close("scan_failed", "Bluetooth scanning failed. Try again.") }
    }

    private fun connect(result: ScanResult) {
      if (gatt != null) return
      mark("found")
      scanner.stopScan(scan)
      gatt = result.device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
      if (gatt == null) close("connect_failed", "Could not connect to the paired phone.")
    }

    private fun discover(connection: BluetoothGatt) {
      if (connection !== gatt || discovered) return
      discovered = true
      discoveryFallback?.let(main::removeCallbacks)
      discoveryFallback = null
      if (mtu < 128) { close("mtu_too_small", "Could not negotiate a secure Bluetooth transfer. Try again."); return }
      if (!connection.discoverServices()) close("discovery_failed", "Could not find the secure Inkhop service.")
    }

    private fun characteristic(uuid: UUID): BluetoothGattCharacteristic {
      return gatt?.getService(SecureChannel.SERVICE)?.getCharacteristic(uuid)
          ?: throw IllegalStateException("Missing secure characteristic")
    }

    private fun read(uuid: UUID) {
      if (gatt?.readCharacteristic(characteristic(uuid)) != true) throw IllegalStateException("Read failed")
    }

    @Suppress("DEPRECATION")
    private fun write(uuid: UUID, value: ByteArray) {
      if (value.size > mtu - 3) throw IllegalStateException("Write exceeds negotiated MTU")
      val target = characteristic(uuid)
      target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      target.value = value
      if (gatt?.writeCharacteristic(target) != true) throw IllegalStateException("Write failed")
    }

    private val callback = object : BluetoothGattCallback() {
      override fun onConnectionStateChange(connection: BluetoothGatt, status: Int, newState: Int) = event {
        if (connection !== gatt) return@event
        if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
          close("disconnected", "The phone disconnected. Your queued link can be retried.")
        } else if (newState == BluetoothProfile.STATE_CONNECTED) {
          mark("connected")
          connection.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
          if (!connection.requestMtu(517)) discover(connection)
          else {
            discoveryFallback = Runnable { if (session === this@ReceiveSession) discover(connection) }
                .also { main.postDelayed(it, 5000L) }
          }
        }
      }

      override fun onMtuChanged(connection: BluetoothGatt, value: Int, status: Int) = event {
        if (connection !== gatt) return@event
        if (status == BluetoothGatt.GATT_SUCCESS) mtu = value
        mark("mtu")
        discover(connection)
      }

      override fun onServicesDiscovered(connection: BluetoothGatt, status: Int) = event {
        if (connection !== gatt) return@event
        if (status != BluetoothGatt.GATT_SUCCESS) throw IllegalStateException("Discovery failed")
        mark("services")
        read(SecureChannel.CHALLENGE)
      }

      @Suppress("DEPRECATION")
      override fun onCharacteristicRead(connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        val value = characteristic.value?.clone()
        event {
          if (connection !== gatt || receive == null) return@event
          if (status != BluetoothGatt.GATT_SUCCESS || value == null) throw IllegalStateException("Read failed")
          when (characteristic.uuid) {
            SecureChannel.CHALLENGE -> {
              val nonce = SecureChannel.randomBytes(32)
              channel = SecureChannel.client(secret, value, nonce)
              write(SecureChannel.AUTH, SecureChannel.authentication(secret, value, nonce))
            }
            SecureChannel.METADATA -> {
              val decoded = channel!!.open("phone/metadata", value)
              metadata = JSONObject(String(decoded, StandardCharsets.UTF_8))
              val meta = metadata!!
              if (meta.optInt("v") != SecureChannel.VERSION || meta.optString("id").length !in 1..128) throw IllegalStateException("Invalid metadata")
              read(SecureChannel.URL_FIRST)
            }
            SecureChannel.URL_FIRST -> {
              firstUrl = channel!!.open("phone/url-0", value)
              read(SecureChannel.URL_LAST)
            }
            SecureChannel.URL_LAST -> deliver(SecureChannel.join(firstUrl ?: throw IllegalStateException("Missing URL prefix"), channel!!.open("phone/url-1", value)))
            else -> throw IllegalStateException("Unexpected record")
          }
        }
      }

      override fun onCharacteristicWrite(connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = event {
        if (connection !== gatt) return@event
        if (status != BluetoothGatt.GATT_SUCCESS) throw IllegalStateException("Write rejected")
        if (characteristic.uuid == SecureChannel.AUTH && receive != null) { mark("authenticated"); read(SecureChannel.METADATA) }
        else if (characteristic.uuid == SecureChannel.ACK) {
          val pending = ack ?: return@event
          ack = null
          pending.resolve(true)
          close("complete", "Delivery complete.")
        }
      }
    }

    private fun deliver(bytes: ByteArray) {
      val promise = receive ?: return
      val meta = metadata ?: throw IllegalStateException("Missing metadata")
      val url = String(bytes, StandardCharsets.UTF_8)
      val uri = java.net.URI(url)
      if (bytes.size > 500 || uri.host == null || uri.scheme !in listOf("http", "https")) throw IllegalStateException("Invalid URL")
      receive = null
      mark("received")
      armTimeout(45000L, "session_expired", "The secure session expired. Retry to resend confirmation.")
      promise.resolve(Arguments.createMap().apply {
        putInt("version", SecureChannel.VERSION)
        putString("id", meta.getString("id"))
        putString("title", meta.optString("title"))
        putDouble("createdAt", meta.optLong("createdAt").toDouble())
        // How many more links the phone still holds; absent from 0.6.0 phones.
        putInt("remaining", meta.optInt("remaining", 0).coerceIn(0, 100))
        putMap("timing", Arguments.createMap().apply { marks.forEach { (name, elapsed) -> putInt(name, elapsed) } })
        putString("url", url)
      })
    }

    fun acknowledge(id: String, promise: Promise) {
      if (receive != null || id != metadata?.optString("id") || channel == null) {
        promise.reject("ack_mismatch", "The saved item does not match this secure session."); return
      }
      if (ack != null) { promise.reject("ack_busy", "Confirmation is already pending."); return }
      ack = promise
      try {
        val clear = JSONObject().put("v", SecureChannel.VERSION).put("id", id).put("status", "saved").toString().toByteArray(StandardCharsets.UTF_8)
        write(SecureChannel.ACK, channel!!.seal("supernote/ack", clear))
        armTimeout(10000L, "ack_timeout", "The phone did not confirm receipt. Retry without inserting again.")
      } catch (_: Exception) { close("ack_failed", "Could not send secure confirmation. Retry without inserting again.") }
    }

    fun close(code: String, message: String) {
      if (session !== this) return
      session = null // Invalidate callbacks before disconnecting.
      timeout?.let(main::removeCallbacks)
      discoveryFallback?.let(main::removeCallbacks)
      timeout = null
      discoveryFallback = null
      val pendingReceive = receive
      val pendingAck = ack
      receive = null
      ack = null
      try { scanner.stopScan(scan) } catch (_: Exception) {}
      try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
      gatt = null
      channel = null
      secret.fill(0)
      pendingReceive?.reject(code, message)
      pendingAck?.reject(code, message)
    }
  }
}
