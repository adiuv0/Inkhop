package com.emilianozazueta.linkbridge;

import android.bluetooth.*;
import com.linkbridge.protocol.SecureChannel;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static android.os.Looper.getMainLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class SecureGattTest {
    private ActivityController<MainActivity> controller;
    private BluetoothGattServer server;
    private BluetoothDevice device;
    private BluetoothGattServerCallback callback;
    private LinkOutbox outbox;
    private LinkItem item;
    private byte[] secret;

    @Before public void setup() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).create();
        MainActivity activity = controller.get();
        server = mock(BluetoothGattServer.class);
        device = mock(BluetoothDevice.class);
        when(device.getAddress()).thenReturn("00:00:00:00:00:01");
        secret = SecureChannel.randomBytes(16);
        outbox = new LinkOutbox(activity);
        item = LinkItem.create("https://example.com/Test?case=AbC%20Def#Exact", "Author, Title");
        assertTrue(outbox.enqueue(item));
        set(activity, "activeItem", item);
        set(activity, "pairingSecret", secret);
        set(activity, "gattServer", server);
        Field generation = MainActivity.class.getDeclaredField("transportGeneration"); generation.setAccessible(true);
        Method method = MainActivity.class.getDeclaredMethod("createGattCallback", long.class); method.setAccessible(true);
        callback = (BluetoothGattServerCallback) method.invoke(activity, generation.getLong(activity));
    }
    @After public void close() { controller.destroy(); }

    @Test public void unauthenticatedPeerCannotReadLinkOrForgePlaintextSave() throws Exception {
        read(SecureChannel.CHALLENGE, 1);
        read(SecureChannel.METADATA, 2);
        read(SecureChannel.URL_FIRST, 3);
        write(SecureChannel.ACK, 4, ack());
        verify(server).sendResponse(device, 2, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null);
        verify(server).sendResponse(device, 3, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null);
        verify(server).sendResponse(device, 4, BluetoothGatt.GATT_FAILURE, 0, null);
        assertEquals(1, outbox.count());
    }
    @Test public void wrongPairingCodeCannotUnlockMetadata() throws Exception {
        byte[] challenge = response(read(SecureChannel.CHALLENGE, 1), 1);
        write(SecureChannel.AUTH, 2, SecureChannel.authentication(SecureChannel.randomBytes(16), challenge, SecureChannel.randomBytes(32)));
        verify(server).sendResponse(device, 2, BluetoothGatt.GATT_FAILURE, 0, null);
        read(SecureChannel.METADATA, 3);
        verify(server).sendResponse(device, 3, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null);
        assertEquals(1, outbox.count());
    }
    @Test public void encryptedMetadataAndExactUrlRequireAuthenticatedAck() throws Exception {
        byte[] challenge = response(read(SecureChannel.CHALLENGE, 1), 1);
        byte[] nonce = SecureChannel.randomBytes(32);
        SecureChannel client = SecureChannel.client(secret, challenge, nonce);
        write(SecureChannel.AUTH, 2, SecureChannel.authentication(secret, challenge, nonce));
        verify(server).sendResponse(device, 2, BluetoothGatt.GATT_SUCCESS, 0, null);
        String metadata = new String(client.open("phone/metadata", response(read(SecureChannel.METADATA, 3), 3)), StandardCharsets.UTF_8);
        assertTrue(metadata.contains("Author, Title"));
        byte[] first = client.open("phone/url-0", response(read(SecureChannel.URL_FIRST, 4), 4));
        byte[] last = client.open("phone/url-1", response(read(SecureChannel.URL_LAST, 5), 5));
        assertEquals(item.url, new String(SecureChannel.join(first, last), StandardCharsets.UTF_8));
        byte[] altered = client.seal("supernote/ack", ack()); altered[altered.length - 1] ^= 1;
        write(SecureChannel.ACK, 6, altered);
        verify(server).sendResponse(device, 6, BluetoothGatt.GATT_FAILURE, 0, null);
        assertEquals(1, outbox.count());
        write(SecureChannel.ACK, 7, client.seal("supernote/ack", ack()));
        verify(server).sendResponse(device, 7, BluetoothGatt.GATT_SUCCESS, 0, null);
        assertEquals(0, outbox.count());
    }

    @Test public void nextLinkIsServedOnTheSameConnectionAfterASave() throws Exception {
        MainActivity activity = controller.get();
        // Paired, and no advertiser in this test: the open connection is what matters.
        activity.getSharedPreferences("linkbridge-pairing-v2", 0).edit().putString("wrapped", "test").commit();
        set(activity, "adapter", null);
        LinkItem next = LinkItem.create("https://example.com/next", "Next headline");
        assertTrue(outbox.enqueue(next));

        SecureChannel first = handshake(1);
        org.json.JSONObject metadata = new org.json.JSONObject(new String(
            first.open("phone/metadata", response(read(SecureChannel.METADATA, 3), 3)), StandardCharsets.UTF_8));
        assertEquals(1, metadata.getInt("keep"));
        assertEquals(1, metadata.getInt("remaining"));
        write(SecureChannel.ACK, 4, first.seal("supernote/ack", ack()));
        verify(server).sendResponse(device, 4, BluetoothGatt.GATT_SUCCESS, 0, null);
        shadowOf(getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));

        // The server stays open and a new handshake on the same device gets the next link.
        verify(server, never()).close();
        SecureChannel second = handshake(10);
        String nextMetadata = new String(second.open("phone/metadata", response(read(SecureChannel.METADATA, 12), 12)), StandardCharsets.UTF_8);
        assertTrue(nextMetadata.contains(next.id));
        assertTrue(nextMetadata.contains("\"remaining\":0"));
        byte[] urlFirst = second.open("phone/url-0", response(read(SecureChannel.URL_FIRST, 13), 13));
        byte[] urlLast = second.open("phone/url-1", response(read(SecureChannel.URL_LAST, 14), 14));
        assertEquals(next.url, new String(SecureChannel.join(urlFirst, urlLast), StandardCharsets.UTF_8));
        // The first session's keys cannot confirm the second link.
        write(SecureChannel.ACK, 15, first.seal("supernote/ack",
            ("{\"v\":2,\"id\":\"" + next.id + "\",\"status\":\"saved\"}").getBytes(StandardCharsets.UTF_8)));
        verify(server).sendResponse(device, 15, BluetoothGatt.GATT_FAILURE, 0, null);
        assertEquals(1, outbox.count());
    }

    @Test public void queuedLinksAreServedInTheOrderTheyWereShared() throws Exception {
        MainActivity activity = controller.get();
        activity.getSharedPreferences("linkbridge-pairing-v2", 0).edit().putString("wrapped", "test").commit();
        set(activity, "adapter", null);
        assertTrue(outbox.enqueue(LinkItem.create("https://example.com/second", "Second headline")));
        assertTrue(outbox.enqueue(LinkItem.create("https://example.com/third", "Third headline")));

        SecureChannel first = handshake(1);
        write(SecureChannel.ACK, 4, first.seal("supernote/ack", ack()));
        shadowOf(getMainLooper()).idle();

        SecureChannel second = handshake(10);
        String metadata = new String(second.open("phone/metadata", response(read(SecureChannel.METADATA, 12), 12)), StandardCharsets.UTF_8);
        assertTrue(metadata, metadata.contains("Second headline"));
    }

    @Test public void linkOnItsWayIsShownUnlessTheFieldsHoldAnEdit() throws Exception {
        MainActivity activity = controller.get();
        LinkItem shared = LinkItem.create("https://example.com/second", "Second headline");
        assertTrue(outbox.enqueue(shared));
        Method show = MainActivity.class.getDeclaredMethod("showItem", LinkItem.class); show.setAccessible(true);
        Field title = MainActivity.class.getDeclaredField("titleInput"); title.setAccessible(true);
        android.widget.EditText field = (android.widget.EditText) title.get(activity);

        show.invoke(activity, shared);
        field.setText("Half-typed label");
        handshake(1);
        assertEquals("Half-typed label", field.getText().toString());
        callback.onConnectionStateChange(device, 0, BluetoothProfile.STATE_DISCONNECTED);
        shadowOf(getMainLooper()).idle();

        show.invoke(activity, shared);
        handshake(10);
        assertEquals("Author, Title", field.getText().toString());
    }

    private SecureChannel handshake(int firstId) throws Exception {
        byte[] challenge = response(read(SecureChannel.CHALLENGE, firstId), firstId);
        byte[] nonce = SecureChannel.randomBytes(32);
        SecureChannel client = SecureChannel.client(secret, challenge, nonce);
        write(SecureChannel.AUTH, firstId + 1, SecureChannel.authentication(secret, challenge, nonce));
        verify(server).sendResponse(device, firstId + 1, BluetoothGatt.GATT_SUCCESS, 0, null);
        return client;
    }

    private byte[] ack() {
        return ("{\"v\":2,\"id\":\"" + item.id + "\",\"status\":\"saved\"}").getBytes(StandardCharsets.UTF_8);
    }
    private BluetoothGattServer read(java.util.UUID uuid, int id) {
        callback.onCharacteristicReadRequest(device, id, 0, new BluetoothGattCharacteristic(uuid, 0, 0));
        shadowOf(getMainLooper()).idle();
        return server;
    }
    private byte[] response(BluetoothGattServer target, int id) {
        ArgumentCaptor<byte[]> data = ArgumentCaptor.forClass(byte[].class);
        verify(target).sendResponse(eq(device), eq(id), eq(BluetoothGatt.GATT_SUCCESS), eq(0), data.capture());
        return data.getValue();
    }
    private void write(java.util.UUID uuid, int id, byte[] data) {
        callback.onCharacteristicWriteRequest(device, id, new BluetoothGattCharacteristic(uuid, 0, 0), false, true, 0, data);
        shadowOf(getMainLooper()).idle();
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
}
