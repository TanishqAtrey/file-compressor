package com.jcompress.compress;

import com.jcompress.format.ArchiveHeader;
import com.jcompress.format.BlockIndexEntry;
import com.jcompress.util.CompressionStats;
import com.jcompress.util.Crc32Utility;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Splits the input file into fixed-size, independently-compressible
 * blocks (each with its own private LZ77 window) and compresses them
 * concurrently on a fixed thread pool - one of the trade-offs of this
 * design is a slightly smaller LZ77 search window at block boundaries
 * in exchange for embarrassingly-parallel compression and decompression.
 * With a reasonable default block size (512 KiB) the ratio impact is
 * marginal for most real files.
 */
public final class CompressionEngine {

    private final int blockSize;
    private final int maxChain;
    private final int threads;

    public CompressionEngine(int blockSize, int maxChain, int threads) {
        this.blockSize = blockSize;
        this.maxChain = maxChain;
        this.threads = Math.max(1, threads);
    }

    public CompressionStats compress(Path input, Path output) throws IOException {
        long startTime = System.currentTimeMillis();
        long originalSize = Files.size(input);

        long crc32;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(input))) {
            crc32 = Crc32Utility.compute(in);
        }

        int blockCount = originalSize == 0 ? 0 : (int) ((originalSize + blockSize - 1) / blockSize);

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<CompressedBlock>> futures = new ArrayList<>(blockCount);
            for (int i = 0; i < blockCount; i++) {
                final long offset = (long) i * blockSize;
                final int len = (int) Math.min(blockSize, originalSize - offset);
                futures.add(pool.submit(() -> {
                    byte[] data = readRange(input, offset, len);
                    return new BlockCompressor(maxChain).compress(data);
                }));
            }

            List<CompressedBlock> blocks = new ArrayList<>(blockCount);
            for (Future<CompressedBlock> f : futures) {
                blocks.add(f.get());
            }

            String fileName = input.getFileName() == null ? "data" : input.getFileName().toString();
            ArchiveHeader header = new ArchiveHeader(fileName, originalSize, blockSize, blockCount, crc32);

            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(output)))) {
                header.write(out);
                for (CompressedBlock b : blocks) {
                    new BlockIndexEntry(b.type, b.originalLength, b.payload.length).write(out);
                }
                for (CompressedBlock b : blocks) {
                    out.write(b.payload);
                }
            }

            long compressedSize = Files.size(output);
            long elapsed = System.currentTimeMillis() - startTime;
            return new CompressionStats(originalSize, compressedSize, elapsed);

        } catch (ExecutionException e) {
            throw unwrap(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Compression was interrupted", e);
        } finally {
            pool.shutdown();
        }
    }

    private static byte[] readRange(Path path, long offset, int length) throws IOException {
        byte[] buf = new byte[length];
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(offset);
            raf.readFully(buf);
        }
        return buf;
    }

    private static IOException unwrap(ExecutionException e) {
        Throwable cause = e.getCause();
        if (cause instanceof IOException) {
            return (IOException) cause;
        }
        return new IOException("Block compression failed", cause);
    }
}
