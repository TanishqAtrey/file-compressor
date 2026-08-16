package com.jcompress.compress;

import com.jcompress.exception.ArchiveFormatException;
import com.jcompress.format.ArchiveHeader;
import com.jcompress.format.BlockIndexEntry;
import com.jcompress.util.CompressionStats;
import com.jcompress.util.Crc32Utility;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Reads the archive's block index up front (cheap - a few bytes per
 * block), computes every block's payload/output byte offsets from it,
 * then decompresses all blocks concurrently, each worker reading its own
 * slice of the input and writing its own slice of the output directly
 * via random access - no in-memory buffering of the whole file is
 * required on this path.
 */
public final class DecompressionEngine {

    private final int threads;

    public DecompressionEngine(int threads) {
        this.threads = Math.max(1, threads);
    }

    public CompressionStats decompress(Path input, Path output) throws IOException, ArchiveFormatException {
        long startTime = System.currentTimeMillis();
        long archiveSize = Files.size(input);

        ArchiveHeader header;
        List<BlockIndexEntry> index;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(input)))) {
            header = ArchiveHeader.read(in);
            index = new ArrayList<>(header.blockCount);
            for (int i = 0; i < header.blockCount; i++) {
                index.add(BlockIndexEntry.read(in));
            }
        }

        long payloadStart = header.headerByteSize() + (long) header.blockCount * BlockIndexEntry.BYTES;
        long[] payloadOffsets = new long[header.blockCount];
        long[] outputOffsets = new long[header.blockCount];
        long payloadCursor = payloadStart;
        long outputCursor = 0;
        for (int i = 0; i < header.blockCount; i++) {
            payloadOffsets[i] = payloadCursor;
            outputOffsets[i] = outputCursor;
            payloadCursor += index.get(i).compressedLength;
            outputCursor += index.get(i).originalLength;
        }

        try (RandomAccessFile preallocate = new RandomAccessFile(output.toFile(), "rw")) {
            preallocate.setLength(header.originalSize);
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>(header.blockCount);
            for (int i = 0; i < header.blockCount; i++) {
                final int idx = i;
                Callable<Void> task = () -> {
                    BlockIndexEntry entry = index.get(idx);
                    byte[] payload = readRange(input, payloadOffsets[idx], entry.compressedLength);
                    byte[] decoded = new BlockDecompressor().decompress(entry.type, payload, entry.originalLength);
                    writeRange(output, outputOffsets[idx], decoded);
                    return null;
                };
                futures.add(pool.submit(task));
            }
            for (Future<Void> f : futures) {
                f.get();
            }
        } catch (ExecutionException e) {
            throw unwrap(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Decompression was interrupted", e);
        } finally {
            pool.shutdown();
        }

        long actualCrc;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(output))) {
            actualCrc = Crc32Utility.compute(in);
        }
        if (actualCrc != header.crc32) {
            throw new ArchiveFormatException(
                    "CRC32 mismatch after decompression - archive is corrupt (expected "
                            + header.crc32 + ", got " + actualCrc + ")");
        }

        long elapsed = System.currentTimeMillis() - startTime;
        return new CompressionStats(header.originalSize, archiveSize, elapsed);
    }

    public ArchiveHeader readHeader(Path input) throws IOException, ArchiveFormatException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(input)))) {
            return ArchiveHeader.read(in);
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

    private static void writeRange(Path path, long offset, byte[] data) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "rw")) {
            raf.seek(offset);
            raf.write(data);
        }
    }

    private static IOException unwrap(ExecutionException e) throws ArchiveFormatException {
        Throwable cause = e.getCause();
        if (cause instanceof ArchiveFormatException) {
            throw (ArchiveFormatException) cause;
        }
        if (cause instanceof IOException) {
            return (IOException) cause;
        }
        return new IOException("Block decompression failed", cause);
    }
}
