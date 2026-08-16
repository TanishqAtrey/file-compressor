package com.jcompress.lz77;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * LZ77 tokenizer over a single (block-local) byte array.
 *
 * Match candidates are found via a hash table of 3-byte prefixes, each
 * bucket holding a singly-linked chain (through a {@code prev[]} array)
 * of every earlier position with that same 3-byte prefix, newest first.
 * This gives average O(1) candidate lookup instead of the O(n) naive
 * "scan every earlier position" approach, which is what makes this
 * usable on multi-megabyte blocks.
 *
 * "maxChain" bounds how many candidates in a bucket's chain we're
 * willing to walk before settling for the best match found so far -
 * this is the classic compression-ratio/speed dial (mirrors gzip's
 * -1..-9 levels).
 *
 * One-step lazy matching is applied: before committing to a match at
 * position i, we check whether position i+1 yields a strictly longer
 * match. If so we emit a literal at i and let the better match win at
 * i+1 - this alone typically improves ratio a few percent over pure
 * greedy matching, for negligible extra cost.
 */
public final class LZ77Encoder {

    public static final int WINDOW_SIZE = 32768;
    public static final int MIN_MATCH = 3;
    public static final int MAX_MATCH = 258;

    private static final int HASH_BITS = 15;
    private static final int HASH_SIZE = 1 << HASH_BITS;
    private static final int HASH_MASK = HASH_SIZE - 1;

    private final int maxChain;

    /**
     * @param maxChain search effort: higher = better ratio, slower. Typical
     *                 range 16 (fast) to 256+ (max compression).
     */
    public LZ77Encoder(int maxChain) {
        if (maxChain < 1) {
            throw new IllegalArgumentException("maxChain must be >= 1");
        }
        this.maxChain = maxChain;
    }

    public List<Token> encode(byte[] data) {
        int n = data.length;
        List<Token> tokens = new ArrayList<>(Math.max(16, n / 4));
        if (n == 0) {
            return tokens;
        }

        int[] head = new int[HASH_SIZE];
        Arrays.fill(head, -1);
        int[] prev = new int[n];

        int pos = 0;
        while (pos < n) {
            int bestLen = 0;
            int bestDist = 0;

            if (pos + MIN_MATCH <= n) {
                int[] found = findBestMatch(data, n, pos, head, prev);
                bestLen = found[0];
                bestDist = found[1];
                insert(data, pos, head, prev);
            }

            if (bestLen >= MIN_MATCH) {
                // Lazy matching: peek at pos+1 before committing.
                if (pos + 1 < n && pos + 1 + MIN_MATCH <= n) {
                    int[] next = findBestMatch(data, n, pos + 1, head, prev);
                    if (next[0] > bestLen) {
                        tokens.add(Token.literal(data[pos] & 0xFF));
                        pos++;
                        continue;
                    }
                }

                tokens.add(Token.match(bestLen, bestDist));
                int end = pos + bestLen;
                pos++; // pos itself already inserted above
                for (; pos < end; pos++) {
                    if (pos + MIN_MATCH <= n) {
                        insert(data, pos, head, prev);
                    }
                }
            } else {
                tokens.add(Token.literal(data[pos] & 0xFF));
                pos++;
            }
        }
        return tokens;
    }

    /** Returns {bestLength, bestDistance}, bestLength == 0 if nothing usable was found. */
    private int[] findBestMatch(byte[] data, int n, int pos, int[] head, int[] prev) {
        int maxLen = Math.min(MAX_MATCH, n - pos);
        if (maxLen < MIN_MATCH) {
            return new int[]{0, 0};
        }
        int h = hash(data, pos);
        int candidate = head[h];
        int limit = Math.max(0, pos - WINDOW_SIZE);
        int chain = 0;
        int bestLen = 0;
        int bestDist = 0;

        while (candidate >= limit && chain < maxChain) {
            int len = matchLength(data, candidate, pos, maxLen);
            if (len > bestLen) {
                bestLen = len;
                bestDist = pos - candidate;
                if (len >= maxLen) {
                    break;
                }
            }
            candidate = prev[candidate];
            chain++;
        }
        return new int[]{bestLen, bestDist};
    }

    private static void insert(byte[] data, int pos, int[] head, int[] prev) {
        int h = hash(data, pos);
        prev[pos] = head[h];
        head[h] = pos;
    }

    private static int matchLength(byte[] data, int a, int b, int maxLen) {
        int len = 0;
        while (len < maxLen && data[a + len] == data[b + len]) {
            len++;
        }
        return len;
    }

    private static int hash(byte[] data, int pos) {
        int h = ((data[pos] & 0xFF) << 10)
                ^ ((data[pos + 1] & 0xFF) << 5)
                ^ (data[pos + 2] & 0xFF);
        return h & HASH_MASK;
    }
}
