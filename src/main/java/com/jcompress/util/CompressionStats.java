package com.jcompress.util;

public final class CompressionStats {

    public final long originalBytes;
    public final long compressedBytes;
    public final long elapsedMillis;

    public CompressionStats(long originalBytes, long compressedBytes, long elapsedMillis) {
        this.originalBytes = originalBytes;
        this.compressedBytes = compressedBytes;
        this.elapsedMillis = elapsedMillis;
    }

    public double ratioPercent() {
        if (originalBytes == 0) {
            return 0.0;
        }
        return (1.0 - ((double) compressedBytes / (double) originalBytes)) * 100.0;
    }

    public double throughputMbPerSec() {
        if (elapsedMillis == 0) {
            return 0.0;
        }
        double mb = originalBytes / (1024.0 * 1024.0);
        return mb / (elapsedMillis / 1000.0);
    }

    public void print() {
        System.out.printf(
                "Original: %,d bytes  ->  Compressed: %,d bytes  (%.2f%% smaller)%n",
                originalBytes, compressedBytes, ratioPercent());
        System.out.printf(
                "Time: %,d ms   Throughput: %.2f MB/s%n",
                elapsedMillis, throughputMbPerSec());
    }
}
