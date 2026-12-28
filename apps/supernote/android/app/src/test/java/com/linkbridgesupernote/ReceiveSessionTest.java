package com.linkbridgesupernote;

import android.app.Application;
import android.bluetooth.*;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import com.linkbridge.protocol.SecureChannel;
import com.linkbridge.protocol.StreamFrames;
import android.os.Looper;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import java.lang.reflect.*;
import java.time.Duration;
import java.util.UUID;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercises the actual native callbacks, including events already queued when cancelled. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class ReceiveSessionTest {
    private LinkBridgeProbeModule module;
    private final Class<?> sessionClass = findSessionClass();

    @Before public void setup() {
        ReactApplicationContext context = mock(ReactApplicationContext.class);
        when(context.getSharedPreferences(anyString(), anyInt())).thenAnswer(call ->
            RuntimeEnvironment.getApplication().getSharedPreferences(call.getArgument(0), call.getArgument(1)));
        module = new LinkBridgeProbeModule(context);
    }

    @Test public void timeoutThenRetryIgnoresEveryOldGattCallback() throws Exception {
        Promise first = mock(Promise.class);
        Object old = session(first);
        invoke(old, "start");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        verify(first).reject(eq("receive_timeout"), anyString());
        assertNull(field(module, "session"));
        Promise next = mock(Promise.class);
        Object current = session(next);
        BluetoothGatt connection = mock(BluetoothGatt.class);
        set(old, "gatt", connection);
        BluetoothGattCallback callback = (BluetoothGattCallback) field(old, "callback");
        BluetoothGattCharacteristic record = new BluetoothGattCharacteristic(UUID.randomUUID(), 0, 0);
        record.setValue(new byte[] {1});
        callback.onConnectionStateChange(connection, 133, BluetoothProfile.STATE_DISCONNECTED);
        callback.onMtuChanged(connection, 517, 0);
        callback.onServicesDiscovered(connection, 133);
        callback.onCharacteristicRead(connection, record, 133);
        callback.onCharacteristicWrite(connection, record, 133);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(current, field(module, "session"));
        verifyNoInteractions(next, connection);
    }

    @Test public void wrongGattCannotFailCurrentSession() throws Exception {
        Promise promise = mock(Promise.class);
        Object current = session(promise);
        BluetoothGatt expected = mock(BluetoothGatt.class);
        set(current, "gatt", expected);
        BluetoothGattCallback callback = (BluetoothGattCallback) field(current, "callback");
        callback.onConnectionStateChange(mock(BluetoothGatt.class), 133, 0);
        callback.onServicesDiscovered(mock(BluetoothGatt.class), 133);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(current, field(module, "session"));
        verifyNoInteractions(promise, expected);
    }

    @Test public void cancelSettlesPendingAckExactlyOnceAndClearsTimeouts() throws Exception {
        Object current = session(null); // receive already resolved; ACK is outstanding
        Promise ack = mock(Promise.class);
        set(current, "ack", ack);
        invoke(current, "start");
        Promise cancel = mock(Promise.class);
        module.cancelReceive(cancel);
        shadowOf(Looper.getMainLooper()).idle();
        verify(ack).reject(eq("receive_cancelled"), anyString());
        verify(cancel).resolve(true);
        assertNull(field(current, "ack"));
        assertNull(field(current, "timeout"));
        assertNull(field(module, "session"));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60));
        verifyNoMoreInteractions(ack);
    }

    @Test public void queuedCallbackIsIgnoredAfterCancellationAndReplacement() throws Exception {
        Promise oldPromise = mock(Promise.class);
        Object old = session(oldPromise);
        BluetoothGatt connection = mock(BluetoothGatt.class);
        set(old, "gatt", connection);
        BluetoothGattCallback callback = (BluetoothGattCallback) field(old, "callback");
        callback.onConnectionStateChange(connection, 133, 0); // posted, not yet delivered
        Method close = sessionClass.getDeclaredMethod("close", String.class, String.class);
        close.setAccessible(true);
        close.invoke(old, "receive_cancelled", "Cancelled");
        Promise next = mock(Promise.class);
        Object current = session(next);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(current, field(module, "session"));
        verify(oldPromise).reject("receive_cancelled", "Cancelled");
        verifyNoMoreInteractions(oldPromise);
        verifyNoInteractions(next);
    }

    @Test public void confirmedSaveKeepsTheConnectionOnlyWhenBothSidesWantIt() throws Exception {
        Object current = session(null);
        BluetoothGatt connection = mock(BluetoothGatt.class);
        set(current, "gatt", connection);
        Promise ack = mock(Promise.class);
        set(current, "ack", ack);
        set(current, "keepAfterAck", true);
        set(current, "phoneKeepsConnection", true);
        BluetoothGattCallback callback = (BluetoothGattCallback) field(current, "callback");
        callback.onCharacteristicWrite(connection, new BluetoothGattCharacteristic(SecureChannel.ACK, 0, 0), 0);
        shadowOf(Looper.getMainLooper()).idle();
        verify(ack).resolve(true);
        assertSame(current, field(module, "session"));
        assertTrue((Boolean) field(current, "waiting"));
        verify(connection, never()).close();
        // Nobody asks for another link: the connection is let go.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16));
        assertNull(field(module, "session"));
        verify(connection).close();
        verifyNoMoreInteractions(ack);
    }

    @Test public void confirmedSaveClosesForAnOlderPhone() throws Exception {
        Object current = session(null);
        BluetoothGatt connection = mock(BluetoothGatt.class);
        set(current, "gatt", connection);
        Promise ack = mock(Promise.class);
        set(current, "ack", ack);
        set(current, "keepAfterAck", true);
        BluetoothGattCallback callback = (BluetoothGattCallback) field(current, "callback");
        callback.onCharacteristicWrite(connection, new BluetoothGattCharacteristic(SecureChannel.ACK, 0, 0), 0);
        shadowOf(Looper.getMainLooper()).idle();
        verify(ack).resolve(true);
        assertNull(field(module, "session"));
        verify(connection).close();
    }

    @Test public void keptConnectionIsReusedAndFallsBackToScanningWhenItDrops() throws Exception {
        Object current = session(null);
        BluetoothLeScanner scanner = (BluetoothLeScanner) field(current, "scanner");
        BluetoothGatt connection = mock(BluetoothGatt.class);
        BluetoothGattService service = new BluetoothGattService(SecureChannel.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        BluetoothGattCharacteristic challenge = new BluetoothGattCharacteristic(SecureChannel.CHALLENGE, 0, 0);
        service.addCharacteristic(challenge);
        when(connection.getService(SecureChannel.SERVICE)).thenReturn(service);
        when(connection.readCharacteristic(any())).thenReturn(true);
        set(current, "gatt", connection);
        set(current, "waiting", true);

        Promise next = mock(Promise.class);
        module.receiveItem(10000.0, 600.0, next);
        shadowOf(Looper.getMainLooper()).idle();
        verify(connection).readCharacteristic(challenge);
        verify(scanner, never()).startScan(anyList(), any(), any(ScanCallback.class));

        // The phone is still preparing the next link: ask again shortly.
        BluetoothGattCallback callback = (BluetoothGattCallback) field(current, "callback");
        callback.onCharacteristicRead(connection, challenge, BluetoothGatt.GATT_FAILURE);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        verify(connection, times(2)).readCharacteristic(challenge);

        // An older phone drops the connection instead: scan for it in the same receive.
        callback.onConnectionStateChange(connection, 0, BluetoothProfile.STATE_DISCONNECTED);
        shadowOf(Looper.getMainLooper()).idle();
        verify(connection).close();
        verify(scanner).startScan(anyList(), any(), any(ScanCallback.class));
        assertSame(current, field(module, "session"));
        assertNull(field(current, "gatt"));
        verifyNoInteractions(next);
    }

    @Config(sdk = 35, application = Application.class)
    @Test public void phoneWithAChannelIsAnsweredOverItWithoutGatt() throws Exception {
        Promise promise = mock(Promise.class);
        Object current = session(promise);
        BluetoothDevice device = mock(BluetoothDevice.class);
        BluetoothSocket socket = mock(BluetoothSocket.class);
        java.io.PipedOutputStream toPlugin = new java.io.PipedOutputStream();
        java.io.PipedInputStream fromPlugin = new java.io.PipedInputStream(4096);
        when(socket.getInputStream()).thenReturn(new java.io.PipedInputStream(toPlugin, 4096));
        when(socket.getOutputStream()).thenReturn(new java.io.PipedOutputStream(fromPlugin));
        when(device.createInsecureL2capChannel(0x00C1)).thenReturn(socket);

        connect(current, device, StreamFrames.serviceData(SecureChannel.pairingId(new byte[16]), 0x00C1));
        SecureChannel.Handshake phone = new SecureChannel.Handshake();
        StreamFrames.write(toPlugin, StreamFrames.CHALLENGE, phone.challengeBytes());
        pumpUntil(() -> fromPlugin.available() >= 3 + 65);
        StreamFrames.Frame proof = StreamFrames.read(fromPlugin);

        assertEquals(StreamFrames.AUTH, proof.type);
        // The proof is valid for the session's pairing secret, so the phone would unlock the link.
        assertNotNull(phone.accept(new byte[16], proof.payload));
        verify(device, never()).connectGatt(any(), anyBoolean(), any(), anyInt());
        verifyNoInteractions(promise);
        toPlugin.close();
    }

    @Config(sdk = 35, application = Application.class)
    @Test public void channelThatWillNotOpenFallsBackToGattOnTheSamePhone() throws Exception {
        Promise promise = mock(Promise.class);
        Object current = session(promise);
        BluetoothDevice device = mock(BluetoothDevice.class);
        BluetoothSocket socket = mock(BluetoothSocket.class);
        doThrow(new java.io.IOException("refused")).when(socket).connect();
        when(device.createInsecureL2capChannel(0x00C1)).thenReturn(socket);
        when(device.connectGatt(any(), anyBoolean(), any(), anyInt())).thenReturn(mock(BluetoothGatt.class));

        connect(current, device, StreamFrames.serviceData(SecureChannel.pairingId(new byte[16]), 0x00C1));
        pumpUntil(() -> field(current, "gatt") != null);

        verify(device).connectGatt(any(), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE));
        assertNull(field(current, "stream"));
        assertSame(current, field(module, "session"));
        verifyNoInteractions(promise);
    }

    @Config(sdk = 35, application = Application.class)
    @Test public void channelThatKeepsFailingIsSkipped() throws Exception {
        BluetoothDevice device = mock(BluetoothDevice.class);
        BluetoothSocket socket = mock(BluetoothSocket.class);
        doThrow(new java.io.IOException("refused")).when(socket).connect();
        when(device.createInsecureL2capChannel(0x00C1)).thenReturn(socket);
        when(device.connectGatt(any(), anyBoolean(), any(), anyInt())).thenAnswer(call -> mock(BluetoothGatt.class));
        byte[] data = StreamFrames.serviceData(SecureChannel.pairingId(new byte[16]), 0x00C1);

        for (int attempt = 0; attempt < 3; attempt++) {
            Object current = session(mock(Promise.class));
            connect(current, device, data);
            pumpUntil(() -> field(current, "gatt") != null);
            Method close = sessionClass.getDeclaredMethod("close", String.class, String.class);
            close.setAccessible(true);
            close.invoke(current, "receive_cancelled", "Cancelled");
        }

        // Two failed tries, then straight to GATT.
        verify(device, times(2)).createInsecureL2capChannel(0x00C1);
        verify(device, times(3)).connectGatt(any(), anyBoolean(), any(), anyInt());
    }

    @Test public void phoneWithoutAChannelUsesGatt() throws Exception {
        Object current = session(mock(Promise.class));
        BluetoothDevice device = mock(BluetoothDevice.class);
        when(device.connectGatt(any(), anyBoolean(), any(), anyInt())).thenReturn(mock(BluetoothGatt.class));

        connect(current, device, SecureChannel.pairingId(new byte[16]));
        shadowOf(Looper.getMainLooper()).idle();

        verify(device).connectGatt(any(), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE));
        assertNull(field(current, "stream"));
    }

    @Test public void unusableAddressIsReportedAsSuchAndNotAsAPairingProblem() throws Exception {
        Promise promise = mock(Promise.class);
        Object current = session(promise);
        set(current, "metadata", new org.json.JSONObject().put("v", 2).put("id", "one"));
        Method deliver = sessionClass.getDeclaredMethod("deliver", byte[].class);
        deliver.setAccessible(true);
        deliver.invoke(current, (Object) "https://example.com/a b".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        verify(promise).reject(eq("invalid_address"), contains("correct or discard that link"));
        assertNull(field(module, "session"));
    }

    private interface Check { boolean ready() throws Exception; }

    /** Runs main-looper work posted by the channel's own threads until the condition holds. */
    private static void pumpUntil(Check check) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (true) {
            shadowOf(Looper.getMainLooper()).idle();
            if (check.ready()) return;
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Timed out waiting for the channel");
            Thread.sleep(10);
        }
    }

    /** Hands the session a scan result for a phone advertising the given service data. */
    private void connect(Object current, BluetoothDevice device, byte[] serviceData) throws Exception {
        android.bluetooth.le.ScanRecord record = mock(android.bluetooth.le.ScanRecord.class);
        when(record.getServiceData(any())).thenReturn(serviceData);
        android.bluetooth.le.ScanResult result = mock(android.bluetooth.le.ScanResult.class);
        when(result.getDevice()).thenReturn(device);
        when(result.getScanRecord()).thenReturn(record);
        Method connect = sessionClass.getDeclaredMethod("connect", android.bluetooth.le.ScanResult.class);
        connect.setAccessible(true);
        connect.invoke(current, result);
    }

    private Object session(Promise promise) throws Exception {
        Constructor<?> ctor = sessionClass.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object value = ctor.newInstance(module, promise, new byte[16], mock(BluetoothLeScanner.class), 3000L);
        set(module, "session", value);
        return value;
    }
    private static Class<?> findSessionClass() {
        for (Class<?> type : LinkBridgeProbeModule.class.getDeclaredClasses())
            if (type.getSimpleName().equals("ReceiveSession")) return type;
        throw new AssertionError("ReceiveSession not found");
    }
    private static Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static void set(Object object, String name, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    private static void invoke(Object object, String name) throws Exception {
        Method method = object.getClass().getDeclaredMethod(name); method.setAccessible(true); method.invoke(object);
    }
}
