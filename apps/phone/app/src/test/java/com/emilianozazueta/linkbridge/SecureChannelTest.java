package com.emilianozazueta.linkbridge;

import com.linkbridge.protocol.SecureChannel;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import static org.junit.Assert.*;

public class SecureChannelTest {
    private static byte[] hex(String text) {
        byte[] value = new byte[text.length() / 2];
        for (int i = 0; i < value.length; i++) value[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        return value;
    }
    private static void rejects(Checked action) throws Exception {
        try { action.run(); fail("Expected authentication rejection"); }
        catch (GeneralSecurityException expected) { }
    }
    private interface Checked { void run() throws Exception; }

    @Test public void hkdfMatchesRfc5869TestCaseOne() throws Exception {
        byte[] ikm = new byte[22]; Arrays.fill(ikm, (byte) 0x0b);
        assertArrayEquals(hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"),
            SecureChannel.hkdf(ikm, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42));
    }
    @Test public void pairingCodeRoundTripsAllBytes() {
        byte[] key = hex("0123456789abcdef0011223344556677");
        assertArrayEquals(key, SecureChannel.parseCode(SecureChannel.formatCode(key).toLowerCase()));
        assertThrows(IllegalArgumentException.class, () -> SecureChannel.parseCode("123456"));
        assertThrows(IllegalArgumentException.class, () -> SecureChannel.parseCode("z123456789abcdef0011223344556677"));
    }
    @Test public void peersAuthenticateAndDecryptButThirdDeviceCannot() throws Exception {
        byte[] key = SecureChannel.randomBytes(16), nonce = SecureChannel.randomBytes(32);
        SecureChannel.Handshake handshake = new SecureChannel.Handshake();
        byte[] challenge = handshake.challengeBytes();
        SecureChannel client = SecureChannel.client(key, challenge, nonce);
        SecureChannel server = handshake.accept(key, SecureChannel.authentication(key, challenge, nonce));
        byte[] original = "https://example.com/Exact?case=%2B#Keep!".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = server.seal("phone/url-0", original);
        assertArrayEquals(original, client.open("phone/url-0", encrypted));
        assertFalse(new String(encrypted, StandardCharsets.UTF_8).contains("https://"));
        SecureChannel impostor = SecureChannel.client(SecureChannel.randomBytes(16), challenge, nonce);
        rejects(() -> impostor.open("phone/url-0", encrypted));
        byte[] ack = client.seal("supernote/ack", "saved".getBytes(StandardCharsets.UTF_8));
        assertEquals("saved", new String(server.open("supernote/ack", ack), StandardCharsets.UTF_8));
    }
    @Test public void rejectsWrongPairingCodeAndConsumedChallenge() throws Exception {
        byte[] key = SecureChannel.randomBytes(16), nonce = SecureChannel.randomBytes(32);
        SecureChannel.Handshake handshake = new SecureChannel.Handshake();
        byte[] challenge = handshake.challengeBytes();
        rejects(() -> handshake.accept(key, SecureChannel.authentication(SecureChannel.randomBytes(16), challenge, nonce)));
        rejects(() -> handshake.accept(key, SecureChannel.authentication(key, challenge, nonce)));
    }
    @Test public void rejectsAuthenticationReplayedOnAnotherConnection() throws Exception {
        byte[] key = SecureChannel.randomBytes(16), nonce = SecureChannel.randomBytes(32);
        SecureChannel.Handshake first = new SecureChannel.Handshake(), second = new SecureChannel.Handshake();
        byte[] request = SecureChannel.authentication(key, first.challengeBytes(), nonce);
        first.accept(key, request);
        rejects(() -> first.accept(key, request));
        rejects(() -> second.accept(key, request));
    }
    @Test public void rejectsTamperingPurposeSwapsAndCrossSessionReplay() throws Exception {
        byte[] key = SecureChannel.randomBytes(16), nonce = SecureChannel.randomBytes(32);
        SecureChannel first = SecureChannel.client(key, SecureChannel.challenge(), nonce);
        SecureChannel second = SecureChannel.client(key, SecureChannel.challenge(), nonce);
        byte[] frame = first.seal("phone/metadata", new byte[]{1, 2, 3});
        rejects(() -> first.open("supernote/ack", frame));
        rejects(() -> first.open("phone/url-0", frame));
        rejects(() -> second.open("phone/metadata", frame));
        frame[frame.length - 1] ^= 1;
        rejects(() -> first.open("phone/metadata", frame));
    }
    @Test public void recordsFitGattAndRejectOversizeOrPlaintext() throws Exception {
        SecureChannel channel = SecureChannel.client(SecureChannel.randomBytes(16), SecureChannel.challenge(), SecureChannel.randomBytes(32));
        assertEquals(512, channel.seal("phone/metadata", new byte[SecureChannel.MAX_CLEAR]).length);
        rejects(() -> channel.seal("phone/metadata", new byte[SecureChannel.MAX_CLEAR + 1]));
        rejects(() -> channel.open("supernote/ack", "{\"status\":\"saved\"}".getBytes(StandardCharsets.UTF_8)));
        rejects(() -> channel.open("phone/url-0", new byte[513]));
    }
    @Test public void encryptionUsesFreshNoncesAndPairIdsDiffer() throws Exception {
        byte[] key = SecureChannel.randomBytes(16);
        SecureChannel channel = SecureChannel.client(key, SecureChannel.challenge(), SecureChannel.randomBytes(32));
        assertFalse(Arrays.equals(channel.seal("phone/url-0", new byte[1]), channel.seal("phone/url-0", new byte[1])));
        assertArrayEquals(SecureChannel.pairingId(key), SecureChannel.pairingId(key));
        assertFalse(Arrays.equals(SecureChannel.pairingId(key), SecureChannel.pairingId(SecureChannel.randomBytes(16))));
    }
}
