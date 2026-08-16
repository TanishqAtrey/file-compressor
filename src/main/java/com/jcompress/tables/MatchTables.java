package com.jcompress.tables;

/**
 * Base + extra-bits tables used to encode LZ77 match lengths and distances
 * with a small, Huffman-friendly symbol alphabet instead of raw integers.
 *
 * A match length (3..258) is mapped to one of 29 length symbols, each
 * covering a range of lengths; the exact length within that range is
 * recovered from a handful of "extra" raw bits. Distances (1..32768) are
 * mapped the same way onto 30 distance symbols. This is the same general
 * scheme standardized in RFC 1951 (DEFLATE) - it keeps the Huffman
 * alphabets tiny while still addressing a 32KB window and 258-byte matches.
 *
 * Literal/length alphabet layout used by this codec:
 *   0..255   -> literal byte
 *   256      -> end-of-block marker
 *   257..285 -> length symbol (base + extra bits below)
 */
public final class MatchTables {

    private MatchTables() {
    }

    public static final int LITERAL_ALPHABET_SIZE = 286; // 0..285
    public static final int END_OF_BLOCK = 256;
    public static final int LENGTH_SYMBOL_BASE = 257;
    public static final int DISTANCE_ALPHABET_SIZE = 30;

    public static final int MIN_MATCH_LENGTH = 3;
    public static final int MAX_MATCH_LENGTH = 258;

    // index = length symbol - 257
    private static final int[] LENGTH_BASE = {
            3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
            35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258
    };
    private static final int[] LENGTH_EXTRA_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
            3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0
    };

    // index = distance symbol
    private static final int[] DIST_BASE = {
            1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193,
            257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145,
            8193, 12289, 16385, 24577
    };
    private static final int[] DIST_EXTRA_BITS = {
            0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6,
            7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13
    };

    public static final class Coded {
        public final int symbol;
        public final int extraBits;
        public final int extraValue;

        Coded(int symbol, int extraBits, int extraValue) {
            this.symbol = symbol;
            this.extraBits = extraBits;
            this.extraValue = extraValue;
        }
    }

    public static Coded encodeLength(int length) {
        if (length < MIN_MATCH_LENGTH || length > MAX_MATCH_LENGTH) {
            throw new IllegalArgumentException("length out of range: " + length);
        }
        int idx = findRange(LENGTH_BASE, length);
        int extraBits = LENGTH_EXTRA_BITS[idx];
        int extraValue = length - LENGTH_BASE[idx];
        return new Coded(LENGTH_SYMBOL_BASE + idx, extraBits, extraValue);
    }

    public static int lengthExtraBits(int lengthSymbol) {
        return LENGTH_EXTRA_BITS[lengthSymbol - LENGTH_SYMBOL_BASE];
    }

    public static int lengthBase(int lengthSymbol) {
        return LENGTH_BASE[lengthSymbol - LENGTH_SYMBOL_BASE];
    }

    public static Coded encodeDistance(int distance) {
        if (distance < 1 || distance > 32768) {
            throw new IllegalArgumentException("distance out of range: " + distance);
        }
        int idx = findRange(DIST_BASE, distance);
        int extraBits = DIST_EXTRA_BITS[idx];
        int extraValue = distance - DIST_BASE[idx];
        return new Coded(idx, extraBits, extraValue);
    }

    public static int distExtraBits(int distSymbol) {
        return DIST_EXTRA_BITS[distSymbol];
    }

    public static int distBase(int distSymbol) {
        return DIST_BASE[distSymbol];
    }

    /** Finds the highest index whose base value is <= target. */
    private static int findRange(int[] base, int target) {
        int lo = 0, hi = base.length - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (base[mid] <= target) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }
}
