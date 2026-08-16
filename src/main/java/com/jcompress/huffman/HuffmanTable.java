package com.jcompress.huffman;

import com.jcompress.io.BitInputStream;
import com.jcompress.io.BitOutputStream;

import java.io.IOException;

/**
 * A canonical Huffman code table for one alphabet, built purely from an
 * array of per-symbol code lengths (RFC 1951 section 3.2.2 assignment
 * rule). Because the mapping from "code lengths" to "actual bit patterns"
 * is fully deterministic, only the lengths need to be transmitted for the
 * decoder to reconstruct the identical table - no explicit code table.
 *
 * Decoding uses a flat lookup table of size 2^MAX_CODE_LENGTH: the next
 * MAX_CODE_LENGTH bits of the stream are peeked at once, and a single
 * array access yields both the decoded symbol and how many of those bits
 * actually belonged to it.
 */
public final class HuffmanTable {

    private final int[] lengths;
    private final int[] codes;          // canonical code per symbol (encode side)
    private final int[] decodeSymbol;   // table[bits] -> symbol (decode side)
    private final int[] decodeLength;   // table[bits] -> code length

    public HuffmanTable(int[] codeLengths) {
        this.lengths = codeLengths;
        this.codes = assignCanonicalCodes(codeLengths);

        int tableSize = 1 << HuffmanCodeLengths.MAX_CODE_LENGTH;
        this.decodeSymbol = new int[tableSize];
        this.decodeLength = new int[tableSize];
        buildDecodeTable();
    }

    public static int[] assignCanonicalCodes(int[] lengths) {
        int maxLen = HuffmanCodeLengths.MAX_CODE_LENGTH;
        int[] countPerLength = new int[maxLen + 1];
        for (int len : lengths) {
            if (len > 0) {
                countPerLength[len]++;
            }
        }
        int[] nextCode = new int[maxLen + 1];
        int code = 0;
        for (int bits = 1; bits <= maxLen; bits++) {
            code = (code + countPerLength[bits - 1]) << 1;
            nextCode[bits] = code;
        }
        int[] codes = new int[lengths.length];
        for (int sym = 0; sym < lengths.length; sym++) {
            int len = lengths[sym];
            if (len > 0) {
                codes[sym] = nextCode[len];
                nextCode[len]++;
            }
        }
        return codes;
    }

    private void buildDecodeTable() {
        int maxLen = HuffmanCodeLengths.MAX_CODE_LENGTH;
        for (int sym = 0; sym < lengths.length; sym++) {
            int len = lengths[sym];
            if (len == 0) {
                continue;
            }
            int code = codes[sym];
            int shift = maxLen - len;
            int start = code << shift;
            int count = 1 << shift;
            for (int i = 0; i < count; i++) {
                int index = start + i;
                decodeSymbol[index] = sym;
                decodeLength[index] = len;
            }
        }
    }

    public void encodeSymbol(BitOutputStream out, int symbol) throws IOException {
        int len = lengths[symbol];
        if (len == 0) {
            throw new IllegalStateException("Attempt to encode symbol with zero-length code: " + symbol);
        }
        out.writeBits(codes[symbol], len);
    }

    public int decodeSymbol(BitInputStream in) throws IOException {
        int maxLen = HuffmanCodeLengths.MAX_CODE_LENGTH;
        int peeked = in.peekBits(maxLen);
        int len = decodeLength[peeked];
        if (len == 0) {
            throw new IOException("Corrupt Huffman stream: invalid code encountered");
        }
        in.dropBits(len);
        return decodeSymbol[peeked];
    }

    public int[] lengths() {
        return lengths;
    }
}
