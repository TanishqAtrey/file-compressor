package com.jcompress.format;

import com.jcompress.exception.ArchiveFormatException;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Archive layout:
 *
 *   [Header]
 *     magic:int  version:short  nameLen:short  name:utf8bytes
 *     originalSize:long  blockSize:int  blockCount:int  crc32:int(unsigned)
 *   [Block index] (blockCount entries)
 *     type:byte  originalLength:int  compressedLength:int
 *   [Block payloads] (blockCount entries, back to back, lengths from index)
 *
 * The index is written before the payloads specifically so a reader (or
 * parallel decompressor) can compute every block's byte offset up front
 * with a single small sequential read, then jump straight to any block.
 */
public final class ArchiveHeader {

    public final String originalFileName;
    public final long originalSize;
    public final int blockSize;
    public final int blockCount;
    public final long crc32;

    public ArchiveHeader(String originalFileName, long originalSize, int blockSize, int blockCount, long crc32) {
        this.originalFileName = originalFileName;
        this.originalSize = originalSize;
        this.blockSize = blockSize;
        this.blockCount = blockCount;
        this.crc32 = crc32;
    }

    public void write(DataOutputStream out) throws IOException {
        out.writeInt(ArchiveConstants.MAGIC);
        out.writeShort(ArchiveConstants.FORMAT_VERSION);
        byte[] nameBytes = originalFileName.getBytes(StandardCharsets.UTF_8);
        out.writeShort(nameBytes.length);
        out.write(nameBytes);
        out.writeLong(originalSize);
        out.writeInt(blockSize);
        out.writeInt(blockCount);
        out.writeInt((int) crc32);
    }

    public static ArchiveHeader read(DataInputStream in) throws IOException, ArchiveFormatException {
        int magic = in.readInt();
        if (magic != ArchiveConstants.MAGIC) {
            throw new ArchiveFormatException("Not a JCompress archive (bad magic number)");
        }
        short version = in.readShort();
        if (version != ArchiveConstants.FORMAT_VERSION) {
            throw new ArchiveFormatException("Unsupported archive version: " + version);
        }
        int nameLen = in.readUnsignedShort();
        byte[] nameBytes = new byte[nameLen];
        in.readFully(nameBytes);
        String name = new String(nameBytes, StandardCharsets.UTF_8);
        long originalSize = in.readLong();
        int blockSize = in.readInt();
        int blockCount = in.readInt();
        long crc32 = in.readInt() & 0xFFFFFFFFL;
        return new ArchiveHeader(name, originalSize, blockSize, blockCount, crc32);
    }

    /** Fixed header size for a given filename, in bytes - lets the caller compute the block index offset. */
    public int headerByteSize() {
        return 4 + 2 + 2 + originalFileName.getBytes(StandardCharsets.UTF_8).length + 8 + 4 + 4 + 4;
    }
}
