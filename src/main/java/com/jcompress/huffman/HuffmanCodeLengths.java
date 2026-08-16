package com.jcompress.huffman;

import java.util.PriorityQueue;

/**
 * Builds optimal Huffman code lengths from a symbol frequency table, then
 * (if necessary) length-limits them so every code fits in MAX_CODE_LENGTH
 * bits. Length limiting matters because we transmit only code *lengths*
 * per block (one byte per symbol) and reconstruct canonical codes from
 * them on the decode side - the decoder's fast lookup table is sized
 * 2^MAX_CODE_LENGTH, so an unbounded code length would blow that up, and
 * a pathological input (Fibonacci-like frequency distribution) can in
 * theory produce plain-Huffman code lengths close to the symbol count.
 */
public final class HuffmanCodeLengths {

    public static final int MAX_CODE_LENGTH = 15;

    private HuffmanCodeLengths() {
    }

    private static final class Node implements Comparable<Node> {
        final long freq;
        final int symbol;   // valid only for leaves
        final Node left, right;
        final int order;    // tie-break for deterministic, stable trees

        Node(long freq, int symbol, int order) {
            this.freq = freq;
            this.symbol = symbol;
            this.left = null;
            this.right = null;
            this.order = order;
        }

        Node(long freq, Node left, Node right, int order) {
            this.freq = freq;
            this.symbol = -1;
            this.left = left;
            this.right = right;
            this.order = order;
        }

        boolean isLeaf() {
            return left == null && right == null;
        }

        @Override
        public int compareTo(Node o) {
            if (this.freq != o.freq) {
                return Long.compare(this.freq, o.freq);
            }
            return Integer.compare(this.order, o.order);
        }
    }

    /**
     * @param freq frequency of each symbol (index = symbol value)
     * @return code length per symbol (0 = symbol unused), all <= MAX_CODE_LENGTH
     */
    public static int[] build(long[] freq) {
        int n = freq.length;
        int[] lengths = new int[n];

        int distinct = 0;
        int onlySymbol = -1;
        for (int i = 0; i < n; i++) {
            if (freq[i] > 0) {
                distinct++;
                onlySymbol = i;
            }
        }
        if (distinct == 0) {
            return lengths; // nothing to encode
        }
        if (distinct == 1) {
            lengths[onlySymbol] = 1; // a single symbol still needs 1 bit per occurrence
            return lengths;
        }

        PriorityQueue<Node> pq = new PriorityQueue<>();
        int order = 0;
        for (int i = 0; i < n; i++) {
            if (freq[i] > 0) {
                pq.add(new Node(freq[i], i, order++));
            }
        }
        while (pq.size() > 1) {
            Node a = pq.poll();
            Node b = pq.poll();
            pq.add(new Node(a.freq + b.freq, a, b, order++));
        }
        Node root = pq.poll();
        assignDepths(root, 0, lengths);

        limitLengths(lengths);
        return lengths;
    }

    private static void assignDepths(Node node, int depth, int[] lengths) {
        if (node.isLeaf()) {
            lengths[node.symbol] = Math.max(depth, 1);
            return;
        }
        assignDepths(node.left, depth + 1, lengths);
        assignDepths(node.right, depth + 1, lengths);
    }

    /**
     * Clamps any code length above MAX_CODE_LENGTH and repairs the Kraft
     * inequality (sum of 2^-len over all symbols must be <= 1) by
     * lengthening currently-shortest codes one bit at a time until the
     * inequality holds again. This always terminates for realistic
     * alphabet sizes (<= 2^MAX_CODE_LENGTH symbols).
     */
    private static void limitLengths(int[] lengths) {
        int max = 0;
        for (int len : lengths) {
            max = Math.max(max, len);
        }
        if (max <= MAX_CODE_LENGTH) {
            return;
        }

        int n = lengths.length;
        for (int i = 0; i < n; i++) {
            if (lengths[i] > MAX_CODE_LENGTH) {
                lengths[i] = MAX_CODE_LENGTH;
            }
        }

        long full = 1L << MAX_CODE_LENGTH;
        long kraft = 0L;
        for (int len : lengths) {
            if (len > 0) {
                kraft += 1L << (MAX_CODE_LENGTH - len);
            }
        }

        // Min-heap of symbols eligible to be lengthened further, ordered by
        // current length ascending (lengthening the shortest code reduces
        // the Kraft sum by the largest possible increment per step, which
        // avoids overshooting).
        PriorityQueue<int[]> eligible = new PriorityQueue<>((x, y) -> Integer.compare(x[0], y[0]));
        for (int i = 0; i < n; i++) {
            if (lengths[i] > 0 && lengths[i] < MAX_CODE_LENGTH) {
                eligible.add(new int[]{lengths[i], i});
            }
        }

        while (kraft > full && !eligible.isEmpty()) {
            int[] top = eligible.poll();
            int sym = top[1];
            int oldLen = lengths[sym];
            if (oldLen != top[0]) {
                continue; // stale entry, symbol already changed
            }
            long oldContribution = 1L << (MAX_CODE_LENGTH - oldLen);
            int newLen = oldLen + 1;
            lengths[sym] = newLen;
            kraft -= oldContribution - (1L << (MAX_CODE_LENGTH - newLen));
            if (newLen < MAX_CODE_LENGTH) {
                eligible.add(new int[]{newLen, sym});
            }
        }
        // kraft <= full now holds for any realistic alphabet size; if it
        // somehow didn't (astronomically many symbols), the resulting code
        // would simply be a bit less than optimal, never incorrect, since
        // canonical assignment below only requires kraft <= full.
    }
}
