package com.jcompress.format;

public final class ArchiveConstants {

    private ArchiveConstants() {
    }

    /** "JCPZ" - identifies a JCompress archive. */
    public static final int MAGIC = 0x4A_43_50_5A;

    public static final short FORMAT_VERSION = 1;

    public static final byte BLOCK_TYPE_STORED = 0;
    public static final byte BLOCK_TYPE_COMPRESSED = 1;

    public static final int DEFAULT_BLOCK_SIZE = 1 << 19; // 512 KiB
    public static final int DEFAULT_MAX_CHAIN = 128;
}
