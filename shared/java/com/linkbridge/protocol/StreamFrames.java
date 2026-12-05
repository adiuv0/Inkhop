package com.linkbridge.protocol;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Carries protocol v2 records over a byte stream, such as an LE L2CAP channel.
 *
 * The handshake and the sealed records are exactly those of the GATT transport;
 * only the carrier differs. A stream has no attribute database, so the receiver
 * does not spend seconds discovering one. See docs/SECURE-PROTOCOL.md.
 */
public final class StreamFrames {
    /** Phone to Supernote: a fresh challenge. Starts the secure session for one link. */
    public static final int CHALLENGE = 1;
    /** Supernote to phone: the proof for that challenge. */
    public static final int AUTH = 2;
    /** Phone to Supernote: the sealed records, always in this order. */
    public static final int METADATA = 3, URL_FIRST = 4, URL_LAST = 5;
    /** Supernote to phone: the sealed save confirmation. */
    public static final int ACK = 6;
    /** Phone to Supernote: one byte, 1 when the confirmation was accepted. */
    public static final int ACK_RESULT = 7;

    /** Largest payload: one sealed record, the size of a GATT attribute value. */
    public static final int MAX_PAYLOAD = 512;
    public static final int PAIRING_ID_BYTES = 8;

    public static final class Frame {
        public final int type;
        public final byte[] payload;

        Frame(int type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

    private StreamFrames() { }

    /** One frame: type, two-byte big-endian length, payload. */
    public static byte[] encode(int type, byte[] payload) {
        if (type < CHALLENGE || type > ACK_RESULT || payload == null || payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("Invalid frame");
        }
        byte[] frame = new byte[3 + payload.length];
        frame[0] = (byte) type;
        frame[1] = (byte) (payload.length >> 8);
        frame[2] = (byte) payload.length;
        System.arraycopy(payload, 0, frame, 3, payload.length);
        return frame;
    }

    public static void write(OutputStream out, int type, byte[] payload) throws IOException {
        out.write(encode(type, payload));
        out.flush();
    }

    /** Blocks for one whole frame. Fails on a closed stream or anything malformed. */
    public static Frame read(InputStream in) throws IOException {
        byte[] header = readFully(in, 3);
        int type = header[0] & 255;
        int length = ((header[1] & 255) << 8) | (header[2] & 255);
        if (type < CHALLENGE || type > ACK_RESULT || length > MAX_PAYLOAD) {
            throw new IOException("Invalid frame");
        }
        return new Frame(type, readFully(in, length));
    }

    private static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = in.read(data, offset, length - offset);
            if (count < 0) throw new EOFException("Stream closed");
            offset += count;
        }
        return data;
    }

    /**
     * Scan-response service data for a phone that also listens on an L2CAP
     * channel: the discovery hint followed by the channel's PSM. Receivers that
     * only know the hint still match, because scan filters compare a prefix.
     */
    public static byte[] serviceData(byte[] pairingId, int psm) {
        if (pairingId == null || pairingId.length != PAIRING_ID_BYTES || psm < 1 || psm > 0xFFFF) {
            throw new IllegalArgumentException("Invalid discovery data");
        }
        byte[] data = Arrays.copyOf(pairingId, PAIRING_ID_BYTES + 2);
        data[PAIRING_ID_BYTES] = (byte) (psm >> 8);
        data[PAIRING_ID_BYTES + 1] = (byte) psm;
        return data;
    }

    /** The PSM a phone advertises after its discovery hint, or 0 when it offers only GATT. */
    public static int psm(byte[] serviceData) {
        if (serviceData == null || serviceData.length < PAIRING_ID_BYTES + 2) return 0;
        return ((serviceData[PAIRING_ID_BYTES] & 255) << 8) | (serviceData[PAIRING_ID_BYTES + 1] & 255);
    }
}
