package com.linkbridgesupernote

import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.facebook.react.bridge.*
import com.linkbridge.protocol.SecureChannel
import com.linkbridge.protocol.StreamFrames
import com.linkbridge.protocol.WebAddress
import com.linkbridge.storage.DeliveryStore
import com.linkbridge.storage.PairingStore
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.json.JSONObject
import kotlin.math.ceil

/** All state and callbacks are confined to the main looper; each receive owns its session. */
class LinkBridgeProbeModule(private val context: ReactApplicationContext) :
    ReactContextBaseJavaModule(context) {
  private val main = Handler(Looper.getMainLooper())
  private val pairing = PairingStore(context)
  private val deliveries = DeliveryStore(context)
  private var session: ReceiveSession? = null
  private val streamHealth = StreamHealth()

  /**
   * Remembers when the L2CAP channel keeps failing on this device, so that GATT
   * is used straight away instead of paying for a failed attempt on every link.
   */
  private inner class StreamHealth {
    private val preferences get() = context.getSharedPreferences("inkhop_transport", Context.MODE_PRIVATE)

    fun allowed(): Boolean {
      val failures = preferences.getInt("l2cap_failures", 0)
      val lastFailure = preferences.getLong("l2cap_failed_at", 0L)
      return failures < 2 || System.currentTimeMillis() - lastFailure > RETRY_STREAM_AFTER_MS
    }

    fun failed() {
      preferences.edit()
          .putInt("l2cap_failures", preferences.getInt("l2cap_failures", 0) + 1)
          .putLong("l2cap_failed_at", System.currentTimeMillis())
          .apply()
    }

    fun worked() = reset()

    fun reset() {
      if (preferences.getInt("l2cap_failures", 0) != 0) preferences.edit().remove("l2cap_failures").remove("l2cap_failed_at").apply()
    }
  }

  private companion object {
    /** Longer than this to open the channel and GATT is used instead. */
    const val STREAM_CONNECT_LIMIT_MS = 3000L
    const val RETRY_STREAM_AFTER_MS = 12 * 60 * 60 * 1000L
  }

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
    // A new pairing deserves a fresh try of the faster channel.
    streamHealth.reset()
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

  @ReactMethod fun abandonJournal(id: String, promise: Promise) = onMain(promise) {
    promise.resolve(deliveries.abandon(id))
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

  /**
   * Receives one link. A connection kept open after the previous save is reused
   * when the phone supports it; otherwise the receive scans after [scanDelayMs].
   */
  @ReactMethod fun receiveItem(timeoutMs: Double, scanDelayMs: Double, promise: Promise) = onMain(promise) {
    val existing = session
    if (existing != null) {
      if (existing.idle()) existing.receiveNext(promise, timeoutMs.toLong().coerceIn(3000L, 45000L))
      else promise.reject("bluetooth_busy", "An Inkhop receive is already running.")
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
    current.start(scanDelayMs.toLong().coerceIn(0L, 5000L))
  }

  /** [keepOpen]: more links follow, so keep the connection if the phone supports that. */
  @ReactMethod fun acknowledgeItem(id: String, keepOpen: Boolean, promise: Promise) = onMain(promise) {
    val current = session
    if (current == null) promise.reject("ack_session_missing", "The secure phone connection has closed. Retry to resend confirmation.")
    else current.acknowledge(id, keepOpen, promise)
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
    /** The phone serves the next link to a new handshake on this connection. */
    private var phoneKeepsConnection = false
    /** Keep the connection after the pending confirmation is written. */
    private var keepAfterAck = false
    /** Connected and secured once, waiting for the next receiveItem. */
    private var waiting = false
    /** Receiving over a kept connection; any failure falls back to a scan. */
    private var reusing = false
    private var challengeRetry: Runnable? = null
    private var delayedScan: Runnable? = null
    /** A direct L2CAP channel to the phone, used instead of GATT when the phone offers one. */
    private var stream: StreamLink? = null
    private var streamWatchdog: Runnable? = null
    /** A challenge the phone sent for the next link before it was asked for. */
    private var earlyChallenge: ByteArray? = null
    // Milliseconds from the start of each receive to each milestone. Durations only.
    private var startedAt = SystemClock.elapsedRealtime()
    private val marks = LinkedHashMap<String, Int>()

    private fun mark(name: String) {
      if (name !in marks) marks[name] = (SystemClock.elapsedRealtime() - startedAt).toInt()
    }

    /** Dispatch and identity-check even when an event was queued before close/retry. */
    private fun event(block: () -> Unit) {
      main.post {
        if (session !== this) return@post
        try { block() }
        catch (_: Exception) {
          if (reusing && receive != null) fallBackToScan()
          else close("secure_transfer_failed", "Secure transfer failed. Check that both devices use the same pairing code, then retry.")
        }
      }
    }

    fun idle() = waiting && receive == null && ack == null && (gatt != null || stream != null)

    /** Starts the next receive on the open connection with a fresh handshake. */
    fun receiveNext(promise: Promise, timeoutMs: Long) {
      waiting = false
      reusing = true
      receive = promise
      channel = null
      metadata = null
      firstUrl = null
      phoneKeepsConnection = false
      keepAfterAck = false
      marks.clear()
      startedAt = SystemClock.elapsedRealtime()
      mark("reused")
      armTimeout(timeoutMs, "receive_timeout", "The next link did not arrive. Reopen Inkhop to continue.")
      val link = stream
      if (link != null) {
        // On a stream the phone sends the next challenge by itself once that link is ready.
        mark("l2cap")
        val early = earlyChallenge
        earlyChallenge = null
        if (early != null) {
          try { answerChallenge(link, early) } catch (_: Exception) { fallBackToScan() }
        }
        return
      }
      try { read(SecureChannel.CHALLENGE) } catch (_: Exception) { fallBackToScan() }
    }

    /** The kept connection did not work out: disconnect and find the phone again. */
    private fun fallBackToScan() {
      reusing = false
      challengeRetry?.let(main::removeCallbacks)
      challengeRetry = null
      try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
      gatt = null
      closeStream()
      discovered = false
      mtu = 23
      channel = null
      metadata = null
      firstUrl = null
      mark("fallback")
      startScan()
    }

    /** The phone answers the challenge only once its next link is ready. */
    private fun retryChallenge() {
      challengeRetry = Runnable {
        challengeRetry = null
        if (session === this && reusing && receive != null && channel == null) {
          try { read(SecureChannel.CHALLENGE) } catch (_: Exception) { fallBackToScan() }
        }
      }.also { main.postDelayed(it, 150L) }
    }

    private fun armTimeout(delay: Long, code: String, message: String) {
      timeout?.let(main::removeCallbacks)
      timeout = Runnable { if (session === this) close(code, message) }.also { main.postDelayed(it, delay) }
    }

    fun start() = start(0L)

    fun start(scanDelayMs: Long) {
      armTimeout(timeoutMs, "receive_timeout", "No matching phone was found. Open Inkhop on the paired phone and check that both apps are version 0.6 or newer.")
      if (scanDelayMs <= 0L) { startScan(); return }
      delayedScan = Runnable {
        delayedScan = null
        if (session === this && gatt == null && stream == null) startScan()
      }.also { main.postDelayed(it, scanDelayMs) }
    }

    private fun startScan() {
      try {
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SecureChannel.SERVICE))
            .setServiceData(ParcelUuid(SecureChannel.SERVICE), SecureChannel.pairingId(secret)).build()
        scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan)
      } catch (_: Exception) { close("scan_failed", "Could not scan. Check Bluetooth permissions.") }
    }

    private val scan = object : ScanCallback() {
      override fun onScanResult(callbackType: Int, result: ScanResult) = event { connect(result) }
      override fun onBatchScanResults(results: MutableList<ScanResult>) = event { results.firstOrNull()?.let(::connect) }
      override fun onScanFailed(errorCode: Int) = event { close("scan_failed", "Bluetooth scanning failed. Try again.") }
    }

    private fun connect(result: ScanResult) {
      if (gatt != null || stream != null) return
      mark("found")
      scanner.stopScan(scan)
      val psm = StreamFrames.psm(result.scanRecord?.getServiceData(ParcelUuid(SecureChannel.SERVICE)))
      if (psm > 0 && streamHealth.allowed()) connectStream(result.device, psm) else connectGatt(result.device)
    }

    private fun connectGatt(device: BluetoothDevice) {
      gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
      if (gatt == null) close("connect_failed", "Could not connect to the paired phone.")
    }

    /**
     * Opens the phone's L2CAP channel. Nothing is discovered on it, so the link
     * arrives seconds sooner than over GATT. Any failure before the link has
     * arrived falls back to GATT on the same phone.
     */
    private fun connectStream(device: BluetoothDevice, psm: Int) {
      val socket = if (Build.VERSION.SDK_INT < 29) null else {
        try { device.createInsecureL2capChannel(psm) } catch (_: Exception) { null } catch (_: LinkageError) { null }
      }
      if (socket == null) { streamHealth.failed(); mark("l2capFailed"); connectGatt(device); return }
      val link = StreamLink(device, socket)
      stream = link
      mark("l2cap")
      streamWatchdog = Runnable {
        streamWatchdog = null
        if (session === this && stream === link && !link.connected) streamFailed(link)
      }.also { main.postDelayed(it, STREAM_CONNECT_LIMIT_MS) }
      Thread({
        try {
          socket.connect()
          event {
            if (stream !== link) return@event
            link.connected = true
            streamWatchdog?.let(main::removeCallbacks)
            streamWatchdog = null
            mark("connected")
          }
          val input = socket.inputStream
          while (true) {
            val frame = StreamFrames.read(input)
            event { if (stream === link) onStreamFrame(link, frame) }
          }
        } catch (_: Exception) {
          event { if (stream === link) streamFailed(link) }
        }
      }, "inkhop-l2cap").apply { isDaemon = true }.start()
    }

    private fun answerChallenge(link: StreamLink, challenge: ByteArray) {
      val nonce = SecureChannel.randomBytes(32)
      channel = SecureChannel.client(secret, challenge, nonce)
      link.send(StreamFrames.AUTH, SecureChannel.authentication(secret, challenge, nonce))
    }

    private fun onStreamFrame(link: StreamLink, frame: StreamFrames.Frame) {
      when (frame.type) {
        StreamFrames.CHALLENGE -> {
          if (receive == null) { if (waiting) earlyChallenge = frame.payload; return }
          answerChallenge(link, frame.payload)
        }
        StreamFrames.METADATA -> {
          if (receive == null) return
          mark("authenticated")
          val decoded = channel!!.open("phone/metadata", frame.payload)
          metadata = JSONObject(String(decoded, StandardCharsets.UTF_8))
          val meta = metadata!!
          if (meta.optInt("v") != SecureChannel.VERSION || meta.optString("id").length !in 1..128) throw IllegalStateException("Invalid metadata")
          phoneKeepsConnection = meta.optInt("keep", 0) == 1
        }
        StreamFrames.URL_FIRST -> { if (receive != null) firstUrl = channel!!.open("phone/url-0", frame.payload) }
        StreamFrames.URL_LAST -> {
          if (receive == null) return
          deliver(SecureChannel.join(firstUrl ?: throw IllegalStateException("Missing URL prefix"), channel!!.open("phone/url-1", frame.payload)))
          streamHealth.worked()
        }
        StreamFrames.ACK_RESULT -> {
          val pending = ack ?: return
          if (frame.payload.size != 1 || frame.payload[0] != 1.toByte()) throw IllegalStateException("Confirmation rejected")
          ack = null
          finishAck(pending)
        }
        else -> throw IllegalStateException("Unexpected frame")
      }
    }

    /** The channel could not be opened or has dropped. */
    private fun streamFailed(link: StreamLink) {
      if (stream !== link) return
      val delivered = metadata != null && receive == null
      closeStream()
      when {
        // Waiting for a kept connection's next link: find the phone again.
        reusing && receive != null -> fallBackToScan()
        // Nothing has arrived yet: the phone also serves this link over GATT.
        receive != null && !delivered -> {
          streamHealth.failed()
          channel = null
          metadata = null
          firstUrl = null
          mark("l2capFailed")
          connectGatt(link.device)
        }
        else -> close("disconnected", "The phone disconnected. Your queued link can be retried.")
      }
    }

    private fun closeStream() {
      streamWatchdog?.let(main::removeCallbacks)
      streamWatchdog = null
      earlyChallenge = null
      stream?.close()
      stream = null
    }

    /** After the phone has accepted the confirmation, on either transport. */
    private fun finishAck(pending: Promise) {
      if (keepAfterAck && phoneKeepsConnection) {
        // Stay connected for the next link; give up the connection if it is not asked for soon.
        waiting = true
        reusing = false
        armTimeout(15000L, "idle", "Inkhop stopped waiting for the next link.")
        pending.resolve(true)
      } else {
        pending.resolve(true)
        close("complete", "Delivery complete.")
      }
    }

    private inner class StreamLink(val device: BluetoothDevice, private val socket: BluetoothSocket) {
      var connected = false
      private val writer: ExecutorService = Executors.newSingleThreadExecutor()

      /** Writes off the main thread; a failed write ends the link like a disconnect. */
      fun send(type: Int, payload: ByteArray) {
        val frame = StreamFrames.encode(type, payload)
        writer.execute {
          try {
            socket.outputStream.write(frame)
            socket.outputStream.flush()
          } catch (_: Exception) {
            event { if (stream === this@StreamLink) streamFailed(this@StreamLink) }
          }
        }
      }

      fun close() {
        writer.shutdown()
        try { socket.close() } catch (_: Exception) {}
      }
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
          if (reusing && receive != null) fallBackToScan()
          else close("disconnected", "The phone disconnected. Your queued link can be retried.")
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
          if (status != BluetoothGatt.GATT_SUCCESS && reusing && characteristic.uuid == SecureChannel.CHALLENGE) {
            retryChallenge(); return@event
          }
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
              phoneKeepsConnection = meta.optInt("keep", 0) == 1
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
          finishAck(pending)
        }
      }
    }

    private fun deliver(bytes: ByteArray) {
      val promise = receive ?: return
      val meta = metadata ?: throw IllegalStateException("Missing metadata")
      val url = String(bytes, StandardCharsets.UTF_8)
      if (bytes.size > 500 || !WebAddress.isUsable(url)) {
        // The transfer itself worked, so pairing advice would only mislead.
        close("invalid_address", "The phone sent an address that is not a complete web link. Open Inkhop on the phone, then correct or discard that link.")
        return
      }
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

    fun acknowledge(id: String, keepOpen: Boolean, promise: Promise) {
      if (receive != null || id != metadata?.optString("id") || channel == null) {
        promise.reject("ack_mismatch", "The saved item does not match this secure session."); return
      }
      if (ack != null) { promise.reject("ack_busy", "Confirmation is already pending."); return }
      ack = promise
      keepAfterAck = keepOpen
      try {
        val clear = JSONObject().put("v", SecureChannel.VERSION).put("id", id).put("status", "saved").toString().toByteArray(StandardCharsets.UTF_8)
        val sealed = channel!!.seal("supernote/ack", clear)
        val link = stream
        if (link != null) link.send(StreamFrames.ACK, sealed) else write(SecureChannel.ACK, sealed)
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
      challengeRetry?.let(main::removeCallbacks)
      challengeRetry = null
      delayedScan?.let(main::removeCallbacks)
      delayedScan = null
      waiting = false
      val pendingReceive = receive
      val pendingAck = ack
      receive = null
      ack = null
      try { scanner.stopScan(scan) } catch (_: Exception) {}
      try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
      gatt = null
      closeStream()
      channel = null
      secret.fill(0)
      pendingReceive?.reject(code, message)
      pendingAck?.reject(code, message)
    }
  }
}
