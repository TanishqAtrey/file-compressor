package com.jcompress.format;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

public final class BlockIndexEntry {

    public final byte type;
    public final int originalLength;
    public final int compressedLength;

    public BlockIndexEntry(byte type, int originalLength, int compressedLength) {
        this.type = type;
        this.originalLength = originalLength;
        this.compressedLength = compressedLength;
    }

    public void write(DataOutputStream out) throws IOException {
        out.writeByte(type);
        out.writeInt(originalLength);
        out.writeInt(compressedLength);
    }

    public static BlockIndexEntry read(DataInputStream in) throws IOException {
        byte type = in.readByte();
        int originalLength = in.readInt();
        int compressedLength = in.readInt();
        return new BlockIndexEntry(type, originalLength, compressedLength);
    }

    public static final int BYTES = 1 + 4 + 4;
}
