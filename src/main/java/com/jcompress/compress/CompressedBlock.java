package com.jcompress.compress;

public final class CompressedBlock {
    public final byte type;
    public final int originalLength;
    public final byte[] payload;

    public CompressedBlock(byte type, int originalLength, byte[] payload) {
        this.type = type;
        this.originalLength = originalLength;
        this.payload = payload;
    }
}
