package com.emilianozazueta.linkbridge;

import com.linkbridge.protocol.SecureChannel;
import com.linkbridge.protocol.StreamFrames;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class StreamFramesTest {
    @Test
    public void framesRoundTripInOrder() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] large = new byte[StreamFrames.MAX_PAYLOAD];
        Arrays.fill(large, (byte) 7);
        StreamFrames.write(out, StreamFrames.CHALLENGE, new byte[]{1, 2, 3});
        StreamFrames.write(out, StreamFrames.ACK_RESULT, new byte[0]);
        StreamFrames.write(out, StreamFrames.METADATA, large);

        InputStream in = new ByteArrayInputStream(out.toByteArray());
        StreamFrames.Frame first = StreamFrames.read(in);
        StreamFrames.Frame second = StreamFrames.read(in);
        StreamFrames.Frame third = StreamFrames.read(in);

        assertEquals(StreamFrames.CHALLENGE, first.type);
        assertArrayEquals(new byte[]{1, 2, 3}, first.payload);
        assertEquals(StreamFrames.ACK_RESULT, second.type);
        assertEquals(0, second.payload.length);
        assertEquals(StreamFrames.METADATA, third.type);
        assertArrayEquals(large, third.payload);
        assertThrows(EOFException.class, () -> StreamFrames.read(in));
    }

    @Test
    public void framesSurviveArrivingOneByteAtATime() throws Exception {
        byte[] payload = "sealed record".getBytes(StandardCharsets.UTF_8);
        byte[] encoded = StreamFrames.encode(StreamFrames.URL_FIRST, payload);
        InputStream trickle = new InputStream() {
            private int next;

            @Override
            public int read() {
                return next < encoded.length ? encoded[next++] & 255 : -1;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) {
                if (next >= encoded.length) return -1;
                buffer[offset] = encoded[next++];
                return 1;
            }
        };

        StreamFrames.Frame frame = StreamFrames.read(trickle);

        assertEquals(StreamFrames.URL_FIRST, frame.type);
        assertArrayEquals(payload, frame.payload);
    }

    @Test
    public void malformedFramesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> StreamFrames.encode(0, new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> StreamFrames.encode(8, new byte[1]));
        assertThrows(IllegalArgumentException.class,
            () -> StreamFrames.encode(StreamFrames.ACK, new byte[StreamFrames.MAX_PAYLOAD + 1]));
        // Unknown type, then a length beyond one sealed record, then a frame cut short.
        assertThrows(IOException.class, () -> StreamFrames.read(new ByteArrayInputStream(new byte[]{9, 0, 0})));
        assertThrows(IOException.class, () -> StreamFrames.read(new ByteArrayInputStream(new byte[]{3, 2, 1})));
        assertThrows(EOFException.class, () -> StreamFrames.read(new ByteArrayInputStream(new byte[]{3, 0, 5, 1, 2})));
    }

    @Test
    public void discoveryDataKeepsTheHintAsItsPrefix() throws Exception {
        byte[] pairingId = SecureChannel.pairingId(SecureChannel.randomBytes(16));

        byte[] data = StreamFrames.serviceData(pairingId, 0x00C1);

        // Receivers from before 0.8.0 filter on the eight-byte hint and still match.
        assertArrayEquals(pairingId, Arrays.copyOf(data, StreamFrames.PAIRING_ID_BYTES));
        assertEquals(0x00C1, StreamFrames.psm(data));
        assertEquals(0xFFFE, StreamFrames.psm(StreamFrames.serviceData(pairingId, 0xFFFE)));
    }

    @Test
    public void phonesWithoutAChannelAdvertiseNoPsm() throws Exception {
        byte[] pairingId = SecureChannel.pairingId(SecureChannel.randomBytes(16));

        assertEquals(0, StreamFrames.psm(pairingId));
        assertEquals(0, StreamFrames.psm(null));
        assertThrows(IllegalArgumentException.class, () -> StreamFrames.serviceData(pairingId, 0));
        assertThrows(IllegalArgumentException.class, () -> StreamFrames.serviceData(new byte[4], 0x80));
    }
}
