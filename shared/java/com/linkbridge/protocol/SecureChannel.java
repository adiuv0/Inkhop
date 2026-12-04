package com.linkbridge.protocol;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Protocol v2. No plaintext fallback. See docs/SECURE-PROTOCOL.md. */
public final class SecureChannel {
    public static final int VERSION = 2;
    public static final int MAX_CLEAR = 483; // ATT's 512-byte value minus version, nonce and GCM tag.
    public static final UUID SERVICE = uuid(1), CHALLENGE = uuid(2), AUTH = uuid(3),
        METADATA = uuid(4), URL_FIRST = uuid(5), URL_LAST = uuid(6), ACK = uuid(7);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] key;

    private SecureChannel(byte[] key) { this.key = key; }

    private static UUID uuid(int n) {
        return UUID.fromString(String.format(Locale.ROOT, "7e57b%03d-6e88-4a5c-9f8b-7f9b46351a10", n));
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static String formatCode(byte[] secret) {
        if (secret.length != 16) throw new IllegalArgumentException("Invalid pairing key");
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < secret.length; i++) {
            if (i > 0 && i % 2 == 0) code.append('-');
            code.append(String.format(Locale.ROOT, "%02X", secret[i] & 255));
        }
        return code.toString();
    }

    public static byte[] parseCode(String code) {
        String raw = code.replaceAll("[\\s-]", "");
        if (!raw.matches("[0-9a-fA-F]{32}")) throw new IllegalArgumentException("Enter all 32 characters of the phone's pairing code.");
        byte[] result = new byte[16];
        for (int i = 0; i < result.length; i++) result[i] = (byte) Integer.parseInt(raw.substring(i * 2, i * 2 + 2), 16);
        return result;
    }

    private static byte[] mac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }

    public static byte[] join(byte[] a, byte[] b) {
        byte[] result = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    public static byte[] pairingId(byte[] secret) throws GeneralSecurityException {
        return Arrays.copyOf(mac(secret, bytes("LinkBridge v2 discovery")), 8);
    }

    public static byte[] challenge() { return join(new byte[]{VERSION}, randomBytes(32)); }

    private static void checkChallenge(byte[] challenge) throws GeneralSecurityException {
        if (challenge == null || challenge.length != 33 || challenge[0] != VERSION) throw new GeneralSecurityException("Invalid secure challenge");
    }

    public static byte[] authentication(byte[] secret, byte[] challenge, byte[] clientNonce) throws GeneralSecurityException {
        checkChallenge(challenge);
        if (secret.length != 16 || clientNonce.length != 32) throw new GeneralSecurityException("Invalid key or nonce");
        byte[] proof = mac(secret, join(bytes("LinkBridge v2 authenticate"), join(challenge, clientNonce)));
        return join(new byte[]{VERSION}, join(clientNonce, proof));
    }

    public static SecureChannel client(byte[] secret, byte[] challenge, byte[] clientNonce) throws GeneralSecurityException {
        checkChallenge(challenge);
        if (secret.length != 16 || clientNonce.length != 32) throw new GeneralSecurityException("Invalid key or nonce");
        byte[] salt = Arrays.copyOfRange(challenge, 1, challenge.length);
        byte[] info = join(bytes("LinkBridge v2 session"), clientNonce);
        return new SecureChannel(hkdf(secret, salt, info, 32));
    }

    /** Stateful one-use challenge prevents replaying authentication on a connection. */
    public static final class Handshake {
        private final byte[] challenge = SecureChannel.challenge();
        private boolean consumed;
        public byte[] challengeBytes() { return challenge.clone(); }
        public SecureChannel accept(byte[] secret, byte[] request) throws GeneralSecurityException {
            if (consumed) throw new GeneralSecurityException("Challenge already consumed");
            consumed = true;
            if (request == null || request.length != 65 || request[0] != VERSION) throw new GeneralSecurityException("Invalid authentication");
            byte[] nonce = Arrays.copyOfRange(request, 1, 33);
            if (!MessageDigest.isEqual(authentication(secret, challenge, nonce), request)) throw new GeneralSecurityException("Pairing code does not match");
            return client(secret, challenge, nonce);
        }
    }

    /** RFC 5869 HKDF-SHA256, also tested against the RFC's published test vector. */
    public static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) throws GeneralSecurityException {
        if (length < 1 || length > 255 * 32) throw new GeneralSecurityException("Invalid HKDF length");
        byte[] prk = mac(salt.length == 0 ? new byte[32] : salt, ikm);
        byte[] result = new byte[length], previous = new byte[0];
        int offset = 0;
        for (int counter = 1; offset < length; counter++) {
            previous = mac(prk, join(join(previous, info), new byte[]{(byte) counter}));
            int count = Math.min(previous.length, length - offset);
            System.arraycopy(previous, 0, result, offset, count);
            offset += count;
        }
        return result;
    }

    public byte[] seal(String purpose, byte[] clear) throws GeneralSecurityException {
        if (clear.length > MAX_CLEAR) throw new GeneralSecurityException("Secure record too large");
        byte[] nonce = randomBytes(12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(bytes("LinkBridge v2 " + purpose));
        return join(new byte[]{VERSION}, join(nonce, cipher.doFinal(clear)));
    }

    public byte[] open(String purpose, byte[] record) throws GeneralSecurityException {
        if (record == null || record.length < 29 || record.length > 512 || record[0] != VERSION) throw new GeneralSecurityException("Invalid secure record");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, Arrays.copyOfRange(record, 1, 13)));
        cipher.updateAAD(bytes("LinkBridge v2 " + purpose));
        return cipher.doFinal(record, 13, record.length - 13);
    }
}
