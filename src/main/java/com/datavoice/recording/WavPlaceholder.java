package com.datavoice.recording;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Writes a tiny valid 8 kHz / 8-bit mono WAV so downloads open in a player. Audio is silence. */
final class WavPlaceholder {

    private static final int SAMPLE_RATE = 8000;
    private static final int MAX_DATA_BYTES = 160_000; // keep placeholder files small (~20 s)

    private WavPlaceholder() {
    }

    static void write(Path target, long durationMs) throws IOException {
        int dataLen = (int) Math.min(Math.max(durationMs, 0) / 1000 * SAMPLE_RATE, MAX_DATA_BYTES);
        ByteBuffer bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        bb.putInt(36 + dataLen);
        bb.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        bb.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        bb.putInt(16);
        bb.putShort((short) 1);            // PCM
        bb.putShort((short) 1);            // mono
        bb.putInt(SAMPLE_RATE);
        bb.putInt(SAMPLE_RATE);            // byte rate (8-bit mono)
        bb.putShort((short) 1);            // block align
        bb.putShort((short) 8);            // bits per sample
        bb.put("data".getBytes(StandardCharsets.US_ASCII));
        bb.putInt(dataLen);
        byte[] bytes = bb.array();
        Arrays.fill(bytes, 44, bytes.length, (byte) 0x80); // 8-bit unsigned silence
        Files.write(target, bytes);
    }
}
