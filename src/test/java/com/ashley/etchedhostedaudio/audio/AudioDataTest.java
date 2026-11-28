package com.ashley.etchedhostedaudio.audio;

import org.junit.jupiter.api.Test;
import java.io.InputStream;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class AudioDataTest {
    @Test void chunksReadBackInOrderAndStreamsAreIndependent() throws Exception {
        byte[] big = new byte[3 * 1024 * 1024 + 17];
        for (int i = 0; i < big.length; i++) big[i] = (byte) (i * 31);
        AudioData.Builder b = new AudioData.Builder().add(new byte[] {1, 2, 3});
        b.write(big, 0, big.length);
        b.add(new byte[0]).add(new byte[] {9});
        AudioData data = b.build();
        byte[] expected = new byte[3 + big.length + 1];
        expected[0] = 1; expected[1] = 2; expected[2] = 3;
        System.arraycopy(big, 0, expected, 3, big.length);
        expected[expected.length - 1] = 9;
        assertEquals(expected.length, data.size());
        assertArrayEquals(expected, data.toArray());
        try (InputStream a = data.open(); InputStream c = data.open()) {
            assertEquals(expected.length, a.available());
            assertEquals(1, a.read());
            assertEquals(expected.length - 1, a.available());
            assertArrayEquals(expected, c.readAllBytes());
            assertArrayEquals(Arrays.copyOfRange(expected, 1, expected.length), a.readAllBytes());
            assertEquals(0, a.available());
            assertEquals(-1, a.read());
        }
    }
    @Test void wrappedArrayIsNotExposedForMutation() throws Exception {
        byte[] source = {5, 6, 7};
        AudioData data = AudioData.of(source);
        data.toArray()[0] = 0;
        assertEquals(5, data.open().read());
    }
}
