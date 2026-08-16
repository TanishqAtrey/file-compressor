package com.jcompress.io;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Writes individual bits (MSB-first within each conceptual code, packed
 * into bytes) to an underlying OutputStream. Bits are accumulated in a
 * 64-bit buffer so that writeBits() only touches the underlying stream
 * once per completed byte, instead of once per bit.
 */
public final class BitOutputStream implements AutoCloseable {

    private final OutputStream out;
    private long buffer = 0L;
    private int bitsInBuffer = 0;
    private long totalBitsWritten = 0L;

    public BitOutputStream(OutputStream out) {
        this.out = out;
    }

    /**
     * Writes the low {@code numBits} bits of {@code value} (0..32),
     * most-significant of those bits first.
     */
    public void writeBits(int value, int numBits) throws IOException {
        if (numBits == 0) {
            return;
        }
        if (numBits < 0 || numBits > 32) {
            throw new IllegalArgumentException("numBits out of range: " + numBits);
        }
        long masked = (numBits == 32)
                ? (value & 0xFFFFFFFFL)
                : (value & ((1L << numBits) - 1));

        buffer = (buffer << numBits) | masked;
        bitsInBuffer += numBits;
        totalBitsWritten += numBits;

        while (bitsInBuffer >= 8) {
            bitsInBuffer -= 8;
            out.write((int) ((buffer >>> bitsInBuffer) & 0xFF));
        }
        // Keep only the still-pending low bits so buffer cannot grow unbounded.
        buffer &= (bitsInBuffer == 0) ? 0L : ((1L << bitsInBuffer) - 1);
    }

    public void writeBit(int bit) throws IOException {
        writeBits(bit & 1, 1);
    }

    public long bitsWritten() {
        return totalBitsWritten;
    }

    /** Pads the current byte with zero bits so the stream is byte-aligned. */
    public void align() throws IOException {
        if (bitsInBuffer != 0) {
            int pad = 8 - bitsInBuffer;
            writeBits(0, pad);
        }
    }

    @Override
    public void close() throws IOException {
        align();
        out.flush();
    }
}
