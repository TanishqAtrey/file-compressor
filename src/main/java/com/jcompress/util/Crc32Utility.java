package com.jcompress.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.CRC32;

/**
 * CRC32 is an integrity check, not a compression technique, so this
 * intentionally uses the standard library implementation rather than
 * reinventing the polynomial tables - that would add risk without adding
 * value. The actual compression logic (LZ77 + Huffman) is all original.
 */
public final class Crc32Utility {

    private Crc32Utility() {
    }

    public static long compute(InputStream in) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[1 << 16];
        int read;
        while ((read = in.read(buf)) != -1) {
            crc.update(buf, 0, read);
        }
        return crc.getValue();
    }

    public static long compute(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }
}
