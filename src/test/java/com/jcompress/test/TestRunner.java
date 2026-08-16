package com.jcompress.test;

import java.io.IOException;

/**
 * Dependency-free test runner (no JUnit required to build or run this
 * project). Exits 0 if every check passed, 1 otherwise, so it's usable
 * as a CI gate: {@code java -cp out com.jcompress.test.TestRunner}.
 */
public final class TestRunner {

    public static void main(String[] args) throws IOException {
        System.out.println("Running JCompress test suite\n");

        boolean correctness = CorrectnessTests.run();
        System.out.println();
        boolean huffman = HuffmanStressTest.run();
        System.out.println();

        boolean allPassed = correctness && huffman;
        System.out.println(allPassed ? "ALL TESTS PASSED" : "SOME TESTS FAILED");
        if (!allPassed) {
            System.exit(1);
        }
    }
}
