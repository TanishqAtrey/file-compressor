package com.jcompress.test;

import com.jcompress.huffman.HuffmanCodeLengths;
import com.jcompress.huffman.HuffmanTable;
import com.jcompress.io.BitInputStream;
import com.jcompress.io.BitOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * Deliberately constructs a Fibonacci-like frequency distribution, the
 * classic worst case that drives plain (unlimited) Huffman code lengths
 * up toward n-1 bits for n symbols - here n=286, so unlimited code
 * lengths would badly exceed the 15-bit cap the decoder's flat lookup
 * table relies on. This confirms the length-limiting repair keeps every
 * code <= 15 bits, that it is still a valid prefix code (Kraft
 * inequality holds), and that the resulting table encodes/decodes every
 * symbol correctly under load.
 */
final class HuffmanStressTest {

    static boolean run() throws IOException {
        System.out.println("[HuffmanStressTest] adversarial Fibonacci frequency distribution");

        int n = 286;
        long[] freq = new long[n];
        long a = 1, b = 1;
        for (int i = 0; i < n; i++) {
            freq[i] = a;
            long next = a + b;
            a = b;
            b = next;
        }

        int[] lengths = HuffmanCodeLengths.build(freq);
        int max = 0;
        for (int len : lengths) {
            max = Math.max(max, len);
        }
        System.out.println("  max code length = " + max + " (limit = " + HuffmanCodeLengths.MAX_CODE_LENGTH + ")");
        if (max > HuffmanCodeLengths.MAX_CODE_LENGTH) {
            System.out.println("  FAIL: exceeded MAX_CODE_LENGTH");
            return false;
        }

        double kraft = 0;
        for (int len : lengths) {
            if (len > 0) {
                kraft += Math.pow(2, -len);
            }
        }
        System.out.printf("  Kraft sum = %.6f (must be <= 1.0)%n", kraft);
        if (kraft > 1.0000001) {
            System.out.println("  FAIL: Kraft inequality violated - not a valid prefix code");
            return false;
        }

        HuffmanTable table = new HuffmanTable(lengths);

        Random rnd = new Random(123);
        int[] usable = IntStream.range(0, n).filter(i -> freq[i] > 0).toArray();
        int count = 200_000;
        int[] sequence = new int[count];
        for (int i = 0; i < count; i++) {
            sequence[i] = usable[rnd.nextInt(usable.length)];
        }

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (BitOutputStream out = new BitOutputStream(bos)) {
            for (int s : sequence) {
                table.encodeSymbol(out, s);
            }
        }

        BitInputStream in = new BitInputStream(new ByteArrayInputStream(bos.toByteArray()));
        for (int i = 0; i < count; i++) {
            int decoded = table.decodeSymbol(in);
            if (decoded != sequence[i]) {
                System.out.println("  FAIL: mismatch at index " + i + " expected=" + sequence[i] + " got=" + decoded);
                return false;
            }
        }

        System.out.println("  PASS: " + count + " symbols round-tripped correctly");
        return true;
    }
}
