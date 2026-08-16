package com.jcompress.compress;

import com.jcompress.format.ArchiveConstants;
import com.jcompress.huffman.HuffmanCodeLengths;
import com.jcompress.huffman.HuffmanTable;
import com.jcompress.io.BitOutputStream;
import com.jcompress.lz77.LZ77Encoder;
import com.jcompress.lz77.Token;
import com.jcompress.tables.MatchTables;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Compresses one independent block of data: LZ77 tokenization, followed by
 * two-alphabet canonical Huffman entropy coding of the resulting token
 * stream (mirrors DEFLATE's overall shape). If the compressed form would
 * not actually be smaller than the input, the block is stored raw instead
 * - this bounds worst-case expansion to a few bytes of header overhead,
 * which matters for already-compressed input (jpg, mp4, zip, ...).
 */
public final class BlockCompressor {

    private final int maxChain;

    public BlockCompressor(int maxChain) {
        this.maxChain = maxChain;
    }

    public CompressedBlock compress(byte[] data) throws IOException {
        if (data.length == 0) {
            return new CompressedBlock(ArchiveConstants.BLOCK_TYPE_STORED, 0, new byte[0]);
        }

        List<Token> tokens = new LZ77Encoder(maxChain).encode(data);

        long[] litLenFreq = new long[MatchTables.LITERAL_ALPHABET_SIZE];
        long[] distFreq = new long[MatchTables.DISTANCE_ALPHABET_SIZE];
        litLenFreq[MatchTables.END_OF_BLOCK] = 1;

        for (Token t : tokens) {
            if (t.isMatch) {
                MatchTables.Coded lengthCoded = MatchTables.encodeLength(t.length);
                litLenFreq[lengthCoded.symbol]++;
                MatchTables.Coded distCoded = MatchTables.encodeDistance(t.distance);
                distFreq[distCoded.symbol]++;
            } else {
                litLenFreq[t.literal]++;
            }
        }

        int[] litLenLengths = HuffmanCodeLengths.build(litLenFreq);
        int[] distLengths = HuffmanCodeLengths.build(distFreq);
        HuffmanTable litLenTable = new HuffmanTable(litLenLengths);
        HuffmanTable distTable = new HuffmanTable(distLengths);

        ByteArrayOutputStream bodyBuffer = new ByteArrayOutputStream(data.length / 2 + 64);
        try (BitOutputStream bitOut = new BitOutputStream(bodyBuffer)) {
            for (Token t : tokens) {
                if (t.isMatch) {
                    MatchTables.Coded lengthCoded = MatchTables.encodeLength(t.length);
                    litLenTable.encodeSymbol(bitOut, lengthCoded.symbol);
                    bitOut.writeBits(lengthCoded.extraValue, lengthCoded.extraBits);

                    MatchTables.Coded distCoded = MatchTables.encodeDistance(t.distance);
                    distTable.encodeSymbol(bitOut, distCoded.symbol);
                    bitOut.writeBits(distCoded.extraValue, distCoded.extraBits);
                } else {
                    litLenTable.encodeSymbol(bitOut, t.literal);
                }
            }
            litLenTable.encodeSymbol(bitOut, MatchTables.END_OF_BLOCK);
        }

        ByteArrayOutputStream full = new ByteArrayOutputStream(
                MatchTables.LITERAL_ALPHABET_SIZE + MatchTables.DISTANCE_ALPHABET_SIZE + bodyBuffer.size());
        for (int len : litLenLengths) {
            full.write(len);
        }
        for (int len : distLengths) {
            full.write(len);
        }
        bodyBuffer.writeTo(full);
        byte[] compressedPayload = full.toByteArray();

        if (compressedPayload.length >= data.length) {
            return new CompressedBlock(ArchiveConstants.BLOCK_TYPE_STORED, data.length, data);
        }
        return new CompressedBlock(ArchiveConstants.BLOCK_TYPE_COMPRESSED, data.length, compressedPayload);
    }
}
