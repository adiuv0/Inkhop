package com.linkbridgesupernote;

import android.app.Application;
import android.bluetooth.*;
import android.bluetooth.le.BluetoothLeScanner;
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
