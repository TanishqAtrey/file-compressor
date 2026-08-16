package com.jcompress.cli;

import com.jcompress.compress.CompressionEngine;
import com.jcompress.compress.DecompressionEngine;
import com.jcompress.exception.ArchiveFormatException;
import com.jcompress.format.ArchiveConstants;
import com.jcompress.format.ArchiveHeader;
import com.jcompress.util.CompressionStats;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class Main {

    private static final int[] LEVEL_TO_MAX_CHAIN = {4, 8, 16, 32, 64, 128, 256, 512, 1024};

    public static void main(String[] args) {
        try {
            run(args);
        } catch (ArchiveFormatException e) {
            System.err.println("Archive error: " + e.getMessage());
            System.exit(2);
        } catch (IOException e) {
            System.err.println("I/O error: " + e.getMessage());
            System.exit(2);
        } catch (IllegalArgumentException e) {
            System.err.println("Invalid arguments: " + e.getMessage());
            printUsage();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws IOException, ArchiveFormatException {
        if (args.length < 1) {
            printUsage();
            System.exit(1);
            return;
        }

        String mode = args[0];
        switch (mode) {
            case "c":
            case "compress":
                runCompress(args);
                break;
            case "d":
            case "decompress":
                runDecompress(args);
                break;
            case "i":
            case "info":
                runInfo(args);
                break;
            default:
                printUsage();
                System.exit(1);
        }
    }

    private static void runCompress(String[] args) throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException("compress requires <input> <output>");
        }
        Path input = Paths.get(args[1]);
        Path output = Paths.get(args[2]);

        int level = 6;
        int blockSizeKb = ArchiveConstants.DEFAULT_BLOCK_SIZE / 1024;
        int threads = Runtime.getRuntime().availableProcessors();

        for (int i = 3; i < args.length; i++) {
            switch (args[i]) {
                case "--level":
                    level = Integer.parseInt(args[++i]);
                    break;
                case "--block-size":
                    blockSizeKb = Integer.parseInt(args[++i]);
                    break;
                case "--threads":
                    threads = Integer.parseInt(args[++i]);
                    break;
                default:
                    throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }

        int maxChain = LEVEL_TO_MAX_CHAIN[Math.max(1, Math.min(9, level)) - 1];
        int blockSize = blockSizeKb * 1024;

        System.out.println("Compressing " + input + " -> " + output);
        System.out.println("Level " + level + " | block size " + blockSizeKb + " KiB | " + threads + " thread(s)");

        CompressionEngine engine = new CompressionEngine(blockSize, maxChain, threads);
        CompressionStats stats = engine.compress(input, output);
        stats.print();
    }

    private static void runDecompress(String[] args) throws IOException, ArchiveFormatException {
        if (args.length < 3) {
            throw new IllegalArgumentException("decompress requires <input> <output>");
        }
        Path input = Paths.get(args[1]);
        Path output = Paths.get(args[2]);
        int threads = Runtime.getRuntime().availableProcessors();

        for (int i = 3; i < args.length; i++) {
            if (args[i].equals("--threads")) {
                threads = Integer.parseInt(args[++i]);
            } else {
                throw new IllegalArgumentException("Unknown option: " + args[i]);
            }
        }

        System.out.println("Decompressing " + input + " -> " + output);
        DecompressionEngine engine = new DecompressionEngine(threads);
        CompressionStats stats = engine.decompress(input, output);
        System.out.println("Integrity check passed (CRC32 match).");
        stats.print();
    }

    private static void runInfo(String[] args) throws IOException, ArchiveFormatException {
        if (args.length < 2) {
            throw new IllegalArgumentException("info requires <input>");
        }
        Path input = Paths.get(args[1]);
        DecompressionEngine engine = new DecompressionEngine(1);
        ArchiveHeader header = engine.readHeader(input);
        System.out.println("Original file name : " + header.originalFileName);
        System.out.println("Original size       : " + header.originalSize + " bytes");
        System.out.println("Block size           : " + header.blockSize + " bytes");
        System.out.println("Block count          : " + header.blockCount);
        System.out.printf("CRC32                : %08X%n", header.crc32);
    }

    private static void printUsage() {
        System.out.println("JCompress - LZ77 + Huffman file compressor");
        System.out.println();
        System.out.println("Usage:");
        System.out.println("  jcompress c <input> <output.jcz> [--level 1-9] [--block-size KB] [--threads N]");
        System.out.println("  jcompress d <input.jcz> <output>              [--threads N]");
        System.out.println("  jcompress i <input.jcz>");
    }
}
