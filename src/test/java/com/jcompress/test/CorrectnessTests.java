package com.jcompress.test;

import com.jcompress.compress.CompressionEngine;
import com.jcompress.compress.DecompressionEngine;
import com.jcompress.exception.ArchiveFormatException;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/**
 * Exercises the engines directly (no CLI/process spawning) across the
 * edge cases most likely to break a hand-rolled compressor: empty input,
 * single-byte input, highly repetitive data, incompressible random data,
 * data spanning many blocks under concurrent compression, and corrupted
 * archives.
 */
final class CorrectnessTests {

    static boolean run() throws IOException {
        boolean ok = true;
        ok &= roundTrip("empty", new byte[0], 64 * 1024, 4, 4);
        ok &= roundTrip("single-byte", new byte[]{42}, 64 * 1024, 4, 4);
        ok &= roundTrip("two-bytes", new byte[]{1, 2}, 64 * 1024, 4, 4);
        ok &= roundTrip("repetitive", repeat("The quick brown fox jumps over the lazy dog. ", 40_000), 256 * 1024, 128, 4);
        ok &= roundTrip("all-same-byte", allSame((byte) 'A', 3_000_000), 128 * 1024, 128, 4);
        ok &= roundTrip("random-incompressible", randomBytes(1_500_000, 7), 256 * 1024, 32, 4);
        ok &= roundTrip("multi-block-text", pseudoText(2_000_000), 64 * 1024, 64, 6);
        ok &= corruptionIsDetected();
        return ok;
    }

    private static boolean roundTrip(String name, byte[] data, int blockSize, int maxChain, int threads) throws IOException {
        System.out.println("[CorrectnessTests] " + name + " (" + data.length + " bytes)");
        Path tmp = Files.createTempDirectory("jcompress-test");
        Path src = tmp.resolve("src.bin");
        Path archive = tmp.resolve("out.jcz");
        Path restored = tmp.resolve("restored.bin");
        try {
            Files.write(src, data);

            CompressionEngine compressor = new CompressionEngine(blockSize, maxChain, threads);
            compressor.compress(src, archive);

            DecompressionEngine decompressor = new DecompressionEngine(threads);
            decompressor.decompress(archive, restored);

            byte[] result = Files.readAllBytes(restored);
            boolean equal = Arrays.equals(data, result);
            long archiveSize = Files.size(archive);
            System.out.println("  " + (equal ? "PASS" : "FAIL")
                    + "  original=" + data.length + " compressed=" + archiveSize);
            return equal;
        } catch (ArchiveFormatException e) {
            System.out.println("  FAIL: unexpected archive error: " + e.getMessage());
            return false;
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static boolean corruptionIsDetected() throws IOException {
        System.out.println("[CorrectnessTests] corrupted archive is rejected, not silently mis-decoded");
        Path tmp = Files.createTempDirectory("jcompress-test");
        Path src = tmp.resolve("src.bin");
        Path archive = tmp.resolve("out.jcz");
        Path restored = tmp.resolve("restored.bin");
        try {
            Files.write(src, pseudoText(500_000));
            new CompressionEngine(64 * 1024, 64, 4).compress(src, archive);

            // Flip a byte roughly in the middle of the archive.
            try (RandomAccessFile raf = new RandomAccessFile(archive.toFile(), "rw")) {
                long mid = raf.length() / 2;
                raf.seek(mid);
                int b = raf.read();
                raf.seek(mid);
                raf.write(b ^ 0xFF);
            }

            try {
                new DecompressionEngine(4).decompress(archive, restored);
                System.out.println("  FAIL: corrupted archive decoded without error");
                return false;
            } catch (ArchiveFormatException expected) {
                System.out.println("  PASS: corruption correctly rejected (" + expected.getMessage() + ")");
                return true;
            }
        } finally {
            deleteRecursive(tmp);
        }
    }

    private static byte[] repeat(String s, int times) {
        StringBuilder sb = new StringBuilder(s.length() * times);
        for (int i = 0; i < times; i++) {
            sb.append(s);
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] allSame(byte value, int length) {
        byte[] b = new byte[length];
        Arrays.fill(b, value);
        return b;
    }

    private static byte[] randomBytes(int length, long seed) {
        byte[] b = new byte[length];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static byte[] pseudoText(int approxBytes) {
        String[] words = {"the", "quick", "brown", "fox", "jumps", "over", "lazy", "dog",
                "system", "compress", "file", "data", "network", "protocol", "engine", "block"};
        Random rnd = new Random(42);
        StringBuilder sb = new StringBuilder(approxBytes + 16);
        while (sb.length() < approxBytes) {
            sb.append(words[rnd.nextInt(words.length)]).append(' ');
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void deleteRecursive(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (var stream = Files.walk(root)) {
            stream.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException ignored) {
                    // best-effort cleanup
                }
            });
        }
    }
}
