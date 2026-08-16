package com.jcompress.io;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads individual bits from an underlying InputStream, mirroring
 * BitOutputStream's packing order. Supports peekBits/dropBits separately
 * from readBits so callers (namely the Huffman decoder) can look ahead
 * at a fixed window of bits, decide how many were actually part of the
 * next code, and only consume that many.
 *
 * Once the underlying stream is exhausted, missing bits are synthesized
 * as zero. This is safe for this codec because every encoded block ends
 * with an explicit end-of-block symbol, so real decode logic never
 * needs to interpret bits beyond that marker.
 */
public final class BitInputStream implements AutoCloseable {

    private final InputStream in;
    private long buffer = 0L;
    private int bitsInBuffer = 0;

    public BitInputStream(InputStream in) {
        this.in = in;
    }

    private void fill(int numBits) throws IOException {
        while (bitsInBuffer < numBits) {
            int b = in.read();
            if (b < 0) {
                b = 0; // zero-pad past end of stream
            }
            buffer = (buffer << 8) | (b & 0xFF);
            bitsInBuffer += 8;
        }
    }

    /** Looks at the next numBits bits without consuming them. */
    public int peekBits(int numBits) throws IOException {
        if (numBits == 0) {
            return 0;
        }
        fill(numBits);
        long mask = (numBits == 64) ? -1L : ((1L << numBits) - 1);
        return (int) ((buffer >>> (bitsInBuffer - numBits)) & mask);
    }

    /** Consumes numBits bits that were previously peeked. */
    public void dropBits(int numBits) {
        bitsInBuffer -= numBits;
        buffer &= (bitsInBuffer == 0) ? 0L : ((1L << bitsInBuffer) - 1);
    }

    /** Reads and consumes numBits bits, MSB first. */
    public int readBits(int numBits) throws IOException {
        int v = peekBits(numBits);
        dropBits(numBits);
        return v;
    }

    public int readBit() throws IOException {
        return readBits(1);
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}
