package com.emilianozazueta.linkbridge;

import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothSocket;

import com.linkbridge.protocol.SecureChannel;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** The exchange a stream peer gets, driven the way the L2CAP peer thread drives it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class SecureStreamTest {
    private static final String PEER = "stream:test";
    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private BluetoothSocket socket;
    private LinkOutbox outbox;
    private LinkItem item;
    private byte[] secret;
    private long generation;

    @Before public void setup() throws Exception {
        controller = Robolectric.buildActivity(MainActivity.class).create();
        activity = controller.get();
        socket = mock(BluetoothSocket.class);
        secret = SecureChannel.randomBytes(16);
        outbox = new LinkOutbox(activity);
        item = LinkItem.create("https://example.com/Test?case=AbC%20Def#Exact", "Author, Title");
        assertTrue(outbox.enqueue(item));
        set("activeItem", item);
        set("pairingSecret", secret);
        // The stream server only ever runs beside an open GATT server.
        set("gattServer", mock(BluetoothGattServer.class));
        Field field = MainActivity.class.getDeclaredField("transportGeneration");
        field.setAccessible(true);
        generation = field.getLong(activity);
    }

    @After public void close() {
        controller.destroy();
    }

    @Test public void pairedPeerReceivesTheExactLinkAndItsConfirmationClearsTheOutbox() throws Exception {
        byte[] challenge = challenge();
        byte[] nonce = SecureChannel.randomBytes(32);
        SecureChannel client = SecureChannel.client(secret, challenge, nonce);

        byte[][] records = records(SecureChannel.authentication(secret, challenge, nonce));

        assertNotNull(records);
        JSONObject metadata = new JSONObject(new String(client.open("phone/metadata", records[0]), StandardCharsets.UTF_8));
        assertEquals("Author, Title", metadata.getString("title"));
        assertEquals(item.id, metadata.getString("id"));
        assertEquals(0, metadata.getInt("remaining"));
        byte[] url = SecureChannel.join(client.open("phone/url-0", records[1]), client.open("phone/url-1", records[2]));
        assertEquals(item.url, new String(url, StandardCharsets.UTF_8));

        assertEquals(constant("STREAM_ACK_DONE"), ack(client.seal("supernote/ack", saved(item.id))));
        assertEquals(0, outbox.count());
    }

    @Test public void wrongPairingCodeGetsNoRecords() throws Exception {
        byte[] challenge = challenge();

        assertNull(records(SecureChannel.authentication(
            SecureChannel.randomBytes(16), challenge, SecureChannel.randomBytes(32))));
        // The challenge is spent, so the right code cannot be tried on it afterwards.
        assertNull(records(SecureChannel.authentication(secret, challenge, SecureChannel.randomBytes(32))));
        assertEquals(1, outbox.count());
    }

    @Test public void confirmationMustComeFromThisSessionAndNameThisLink() throws Exception {
        byte[] challenge = challenge();
        byte[] nonce = SecureChannel.randomBytes(32);
        SecureChannel client = SecureChannel.client(secret, challenge, nonce);
        assertNotNull(records(SecureChannel.authentication(secret, challenge, nonce)));
        SecureChannel stranger = SecureChannel.client(secret, SecureChannel.challenge(), SecureChannel.randomBytes(32));

        assertEquals(constant("STREAM_ACK_REJECTED"), ack(saved(item.id)));
        assertEquals(constant("STREAM_ACK_REJECTED"), ack(stranger.seal("supernote/ack", saved(item.id))));
        assertEquals(constant("STREAM_ACK_REJECTED"), ack(client.seal("supernote/ack", saved("another-link"))));
        assertEquals(constant("STREAM_ACK_REJECTED"), ack(client.seal("phone/metadata", saved(item.id))));
        assertEquals(1, outbox.count());
    }

    @Test public void unauthenticatedPeerCannotConfirm() throws Exception {
        challenge();

        assertEquals(constant("STREAM_ACK_REJECTED"), ack(saved(item.id)));
        assertEquals(1, outbox.count());
    }

    @Test public void nextLinkWaitsUntilItIsReadyAndNeedsANewHandshake() throws Exception {
        LinkItem older = LinkItem.create("https://example.com/older", "Older headline");
        controller.destroy();
        controller = Robolectric.buildActivity(MainActivity.class).create();
        activity = controller.get();
        outbox = new LinkOutbox(activity);
        outbox.remove(item.id);
        assertTrue(outbox.enqueue(older));
        assertTrue(outbox.enqueue(item));
        set("activeItem", item);
        set("pairingSecret", secret);
        set("gattServer", mock(BluetoothGattServer.class));
        Field field = MainActivity.class.getDeclaredField("transportGeneration");
        field.setAccessible(true);
        generation = field.getLong(activity);

        byte[] challenge = challenge();
        byte[] nonce = SecureChannel.randomBytes(32);
        SecureChannel client = SecureChannel.client(secret, challenge, nonce);
        byte[][] first = records(SecureChannel.authentication(secret, challenge, nonce));
        assertEquals(1, new JSONObject(new String(client.open("phone/metadata", first[0]), StandardCharsets.UTF_8)).getInt("remaining"));

        assertEquals(constant("STREAM_ACK_MORE"), ack(client.seal("supernote/ack", saved(item.id))));
        assertEquals(1, outbox.count());
        // The transport stays up, but nothing is offered until the next link is ready.
        assertEquals(generation, field.getLong(activity));
        assertSame(constant("STREAM_WAIT"), challenge());

        set("activeItem", outbox.latest());
        byte[] nextChallenge = challenge();
        assertEquals(33, nextChallenge.length);
        // The finished session's proof does not unlock the next link.
        assertNull(records(SecureChannel.authentication(secret, challenge, nonce)));
        assertEquals(1, outbox.count());
    }

    @Test public void stoppedTransportEndsThePeer() throws Exception {
        Method stop = MainActivity.class.getDeclaredMethod("stopSending", String.class);
        stop.setAccessible(true);
        stop.invoke(activity, "Stopped");

        assertSame(constant("STREAM_STOP"), challenge());
        assertEquals(1, outbox.count());
    }

    @Test public void stalledPeerIsDisconnected() throws Exception {
        // The expiry timer runs on the status view, which needs a visible activity.
        controller.destroy();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
        set("activeItem", item);
        set("pairingSecret", secret);
        set("gattServer", mock(BluetoothGattServer.class));
        Field field = MainActivity.class.getDeclaredField("transportGeneration");
        field.setAccessible(true);
        generation = field.getLong(activity);
        challenge();

        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(java.time.Duration.ofSeconds(61));

        verify(socket).close();
    }

    private byte[] challenge() throws Exception {
        Method method = MainActivity.class.getDeclaredMethod(
            "streamChallenge", String.class, long.class, BluetoothSocket.class);
        method.setAccessible(true);
        return (byte[]) method.invoke(activity, PEER, generation, socket);
    }

    private byte[][] records(byte[] request) throws Exception {
        Method method = MainActivity.class.getDeclaredMethod("streamRecords", String.class, long.class, byte[].class);
        method.setAccessible(true);
        return (byte[][]) method.invoke(activity, PEER, generation, request);
    }

    private Object ack(byte[] value) throws Exception {
        Method method = MainActivity.class.getDeclaredMethod("streamAck", String.class, long.class, byte[].class);
        method.setAccessible(true);
        return method.invoke(activity, PEER, generation, value);
    }

    private Object constant(String name) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private void set(String name, Object value) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(activity, value);
    }

    private static byte[] saved(String id) throws Exception {
        return new JSONObject().put("v", 2).put("id", id).put("status", "saved")
            .toString().getBytes(StandardCharsets.UTF_8);
    }
}
