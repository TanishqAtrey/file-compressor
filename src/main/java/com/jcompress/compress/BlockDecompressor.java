package com.jcompress.compress;

import com.jcompress.exception.ArchiveFormatException;
import com.jcompress.format.ArchiveConstants;
import com.jcompress.huffman.HuffmanTable;
import com.jcompress.io.BitInputStream;
import com.jcompress.tables.MatchTables;

import java.io.ByteArrayInputStream;
import java.io.IOException;

public final class BlockDecompressor {

    private static final int LIT_LEN_TABLE_BYTES = MatchTables.LITERAL_ALPHABET_SIZE;
    private static final int DIST_TABLE_BYTES = MatchTables.DISTANCE_ALPHABET_SIZE;

    public byte[] decompress(byte type, byte[] payload, int originalLength) throws IOException, ArchiveFormatException {
        if (originalLength == 0) {
            return new byte[0];
        }
        if (type == ArchiveConstants.BLOCK_TYPE_STORED) {
            if (payload.length != originalLength) {
                throw new ArchiveFormatException("Stored block length mismatch");
            }
            return payload;
        }
        if (type != ArchiveConstants.BLOCK_TYPE_COMPRESSED) {
            throw new ArchiveFormatException("Unknown block type: " + type);
        }
        if (payload.length < LIT_LEN_TABLE_BYTES + DIST_TABLE_BYTES) {
            throw new ArchiveFormatException("Truncated block header");
        }

        int[] litLenLengths = new int[LIT_LEN_TABLE_BYTES];
        for (int i = 0; i < LIT_LEN_TABLE_BYTES; i++) {
            litLenLengths[i] = payload[i] & 0xFF;
        }
        int[] distLengths = new int[DIST_TABLE_BYTES];
        for (int i = 0; i < DIST_TABLE_BYTES; i++) {
            distLengths[i] = payload[LIT_LEN_TABLE_BYTES + i] & 0xFF;
        }
        validateLengths(litLenLengths);
        validateLengths(distLengths);

        HuffmanTable litLenTable = new HuffmanTable(litLenLengths);
        HuffmanTable distTable = new HuffmanTable(distLengths);

        int bodyOffset = LIT_LEN_TABLE_BYTES + DIST_TABLE_BYTES;
        ByteArrayInputStream rawBody = new ByteArrayInputStream(
                payload, bodyOffset, payload.length - bodyOffset);

        byte[] out = new byte[originalLength];
        int outPos = 0;

        try (BitInputStream bitIn = new BitInputStream(rawBody)) {
            while (true) {
                int symbol = litLenTable.decodeSymbol(bitIn);
                if (symbol == MatchTables.END_OF_BLOCK) {
                    break;
                }
                if (symbol < MatchTables.END_OF_BLOCK) {
                    if (outPos >= originalLength) {
                        throw new ArchiveFormatException("Corrupt block: output overrun");
                    }
                    out[outPos++] = (byte) symbol;
                } else {
                    int extraBits = MatchTables.lengthExtraBits(symbol);
                    int extraVal = bitIn.readBits(extraBits);
                    int length = MatchTables.lengthBase(symbol) + extraVal;

                    int distSymbol = distTable.decodeSymbol(bitIn);
                    int distExtraBits = MatchTables.distExtraBits(distSymbol);
                    int distExtraVal = bitIn.readBits(distExtraBits);
                    int distance = MatchTables.distBase(distSymbol) + distExtraVal;

                    int srcPos = outPos - distance;
                    if (srcPos < 0 || outPos + length > originalLength) {
                        throw new ArchiveFormatException("Corrupt block: invalid back-reference");
                    }
                    // Byte-by-byte copy: distance can be smaller than length
                    // (overlapping run), so bulk array copy is not valid here.
                    for (int i = 0; i < length; i++) {
                        out[outPos] = out[srcPos];
                        outPos++;
                        srcPos++;
                    }
                }
            }
        }

        if (outPos != originalLength) {
            throw new ArchiveFormatException("Corrupt block: decoded length mismatch");
        }
        return out;
    }

    private static void validateLengths(int[] lengths) throws ArchiveFormatException {
        for (int len : lengths) {
            if (len < 0 || len > com.jcompress.huffman.HuffmanCodeLengths.MAX_CODE_LENGTH) {
                throw new ArchiveFormatException("Corrupt Huffman table: invalid code length " + len);
            }
        }
    }
}
