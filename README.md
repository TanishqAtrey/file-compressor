# JCompress

A general-purpose file compressor for the JVM, implemented from first principles: **LZ77 dictionary
compression** feeding a **two-alphabet canonical Huffman entropy coder**, the same overall pipeline
shape as DEFLATE (the algorithm behind gzip, zip, and PNG). No `java.util.zip.Deflater` involved — the
compression logic itself is original, built and verified in this repository.

```
input file
   │
   ├─▶ split into independent blocks (default 512 KiB)
   │
   ├─▶ [per block, in parallel]
   │      LZ77 tokenizer (hash-chain match finder, lazy matching)
   │            │
   │            ▼
   │      canonical Huffman entropy coding (length-limited, two alphabets)
   │            │
   │            ▼
   │      STORED fallback if compression didn't help
   │
   └─▶ container format: header + block index + block payloads
                                   │
                                   ▼
                              CRC32 integrity check
```

---

## Table of contents

- [Features](#features)
- [Project structure](#project-structure)
- [Building](#building)
- [Usage](#usage)
- [Archive format](#archive-format)
- [Algorithm design](#algorithm-design)
- [Design decisions and trade-offs](#design-decisions-and-trade-offs)
- [Testing](#testing)
- [Measured performance](#measured-performance)
- [Limitations and possible extensions](#limitations-and-possible-extensions)

---

## Features

- **LZ77 compression** with a hash-chain match finder (average O(1) candidate lookup via 3-byte
  prefix hashing) and one-step **lazy matching** for better ratio at negligible extra cost.
- **Canonical Huffman entropy coding** across two alphabets (literals/lengths, distances), with
  **length-limited code construction** so decoding stays a single O(1) table lookup per symbol —
  verified against an adversarial Fibonacci frequency distribution (the classic Huffman worst case).
- **Block-parallel multithreading** — the file is split into independently compressible/decompressible
  blocks and processed concurrently on a configurable thread pool.
- **Adaptive STORED fallback** — if a block wouldn't actually shrink (already-compressed input,
  high-entropy data), it's stored raw instead, bounding worst-case expansion to a few bytes.
- **CRC32 integrity verification**, checked automatically on every decompression.
- **Configurable compression levels** (1–9, trading speed for ratio, mirroring gzip's dial),
  configurable block size, and configurable thread count.
- **Zero runtime dependencies.** Pure `java.*` standard library.

## Project structure

```
jcompress/
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/com/jcompress/
    │   ├── cli/
    │   │   └── Main.java                  CLI entry point (compress / decompress / info)
    │   ├── compress/
    │   │   ├── CompressedBlock.java       result holder for one compressed block
    │   │   ├── BlockCompressor.java       LZ77 + Huffman for one block, STORED fallback
    │   │   ├── BlockDecompressor.java     inverse of BlockCompressor
    │   │   ├── CompressionEngine.java     splits file, drives thread pool, writes archive
    │   │   └── DecompressionEngine.java   reads index, decodes blocks in parallel, verifies CRC
    │   ├── lz77/
    │   │   ├── Token.java                 literal / match token
    │   │   └── LZ77Encoder.java           hash-chain matcher with lazy matching
    │   ├── huffman/
    │   │   ├── HuffmanCodeLengths.java    optimal + length-limited code length construction
    │   │   └── HuffmanTable.java          canonical code assignment, O(1) table encode/decode
    │   ├── tables/
    │   │   └── MatchTables.java           length/distance base + extra-bits tables
    │   ├── format/
    │   │   ├── ArchiveConstants.java
    │   │   ├── ArchiveHeader.java         .jcz file header (de)serialization
    │   │   └── BlockIndexEntry.java       per-block index record
    │   ├── io/
    │   │   ├── BitOutputStream.java       buffered bit-packing writer
    │   │   └── BitInputStream.java        peek/drop bit reader (for table-driven decode)
    │   ├── util/
    │   │   ├── Crc32Utility.java
    │   │   └── CompressionStats.java
    │   └── exception/
    │       └── ArchiveFormatException.java
    └── test/java/com/jcompress/test/
        ├── TestRunner.java                aggregate runner, CI-friendly exit code
        ├── CorrectnessTests.java          end-to-end round-trip tests, edge cases, corruption
        └── HuffmanStressTest.java         adversarial Huffman length-limiting stress test
```

## Building

Requires JDK 11+. No external dependencies — Maven is optional convenience, not a requirement.

**Plain `javac` (fastest, no internet required):**

```bash
find src/main/java -name "*.java" > sources.txt
javac -d out @sources.txt

cd out && jar cfe ../jcompress.jar com.jcompress.cli.Main com && cd ..
```

**Maven:**

```bash
mvn package
# produces target/jcompress.jar
```

**Run the test suite** (no framework required):

```bash
find src/test/java -name "*.java" > test-sources.txt
javac -cp out -d out @test-sources.txt
java -cp out com.jcompress.test.TestRunner
```

## Usage

```
jcompress c <input> <output.jcz> [--level 1-9] [--block-size KB] [--threads N]
jcompress d <input.jcz> <output>                [--threads N]
jcompress i <input.jcz>
```

```bash
# Compress at max ratio
java -jar jcompress.jar c report.pdf report.jcz --level 9

# Decompress (integrity is verified automatically)
java -jar jcompress.jar d report.jcz report.pdf

# Inspect an archive without extracting it
java -jar jcompress.jar i report.jcz
```

| Flag | Applies to | Default | Effect |
|---|---|---|---|
| `--level` | compress | 6 | 1 = fastest, least effort matching; 9 = slowest, most thorough matching |
| `--block-size` | compress | 512 (KiB) | Smaller = more parallelism, weaker cross-block matching; larger = opposite |
| `--threads` | compress, decompress | available CPU cores | Size of the worker thread pool |

Example output:

```
Compressing big.txt -> big.jcz
Level 6 | block size 256 KiB | 8 thread(s)
Original: 35,997,608 bytes  ->  Compressed: 5,361,470 bytes  (85.11% smaller)
Time: 4,120 ms   Throughput: 8.34 MB/s
```

## Archive format

Custom container format, extension `.jcz`. All multi-byte integers are big-endian.

```
+------------------------------------------------------------+
| HEADER                                                      |
|   magic             int32    "JCPZ" (0x4A43505A)            |
|   version            int16                                  |
|   nameLen            int16                                  |
|   name               utf8[nameLen]                          |
|   originalSize        int64                                 |
|   blockSize          int32                                  |
|   blockCount         int32                                  |
|   crc32              int32   (unsigned, of original data)   |
+------------------------------------------------------------+
| BLOCK INDEX  (blockCount entries)                           |
|   type               int8    0 = STORED, 1 = COMPRESSED     |
|   originalLength     int32                                  |
|   compressedLength   int32                                  |
+------------------------------------------------------------+
| BLOCK PAYLOADS  (blockCount entries, back to back)          |
|   [if COMPRESSED]                                           |
|     litLenCodeLengths   uint8[286]                          |
|     distCodeLengths     uint8[30]                           |
|     huffman bitstream   (byte-aligned at end)                |
|   [if STORED]                                                |
|     raw bytes                                               |
+------------------------------------------------------------+
```

The block index is written **before** the payloads specifically so a reader can compute every
block's byte offset from one small sequential read, then decompress blocks in parallel via random
access — no need to scan the file linearly first.

Huffman tables are **not** stored as explicit code→symbol mappings — only code *lengths* (one byte
per symbol). Canonical Huffman code assignment is a deterministic function of the lengths alone
(RFC 1951 §3.2.2), so the decoder reconstructs the identical table from the lengths without any
explicit code table being transmitted.

## Algorithm design

**LZ77 stage** (`lz77/LZ77Encoder.java`): a 32 KiB sliding window, 3-byte prefix hashing into a hash
table where each bucket is a chain of every earlier matching position (via a `prev[]` linked-list
array), newest first. `maxChain` bounds how far a chain is walked before settling — this is the
speed/ratio dial behind `--level`. One-step **lazy matching** checks whether waiting one byte
produces a longer match before committing to the current one.

**Entropy coding stage** (`huffman/`): the token stream is split into two alphabets — literal/length
(286 symbols: 0–255 literal bytes, 256 end-of-block, 257–285 length codes) and distance (30
symbols) — each with base+extra-bits tables (`tables/MatchTables.java`) so a 32 KiB distance range
costs 30 symbols instead of 32,768. Huffman code lengths are built optimally
(`HuffmanCodeLengths.build`), then **length-limited to 15 bits** by a Kraft-inequality repair pass:
clamp any code that exceeds the limit, then repeatedly lengthen the currently-shortest eligible
code by one bit until the Kraft sum is back under 1. This always terminates for realistic alphabet
sizes and was verified against a Fibonacci frequency distribution (see [Testing](#testing)).

**Decoding** (`HuffmanTable.decodeSymbol`): builds a flat `2^15`-entry lookup table once per block.
Decoding a symbol is one `peekBits(15)` plus one array access — no bit-by-bit tree walking.

## Design decisions and trade-offs

- **Block-local LZ77 windows.** Splitting the file into independent blocks (each with its own LZ77
  window) is what makes both compression *and* decompression embarrassingly parallel — but it means
  matches can't reach across a block boundary. With a reasonable default block size (512 KiB) the
  ratio cost of this is marginal for most real files; it's a knob (`--block-size`) if you want to
  trade it off explicitly.
- **STORED fallback per block, not per file.** Bounds worst-case expansion to a few bytes even on
  incompressible input (already-zipped files, media, random data), while still compressing the
  parts of a mixed file that do compress.
- **Length-limited canonical Huffman over storing full code tables.** Only code lengths are
  transmitted (316 bytes/block overhead), not full trees — smaller, simpler, and the length-limiting
  step guarantees the decoder's flat table stays a fixed, bounded size regardless of input.
- **Two full passes for CRC32 + per-block reads**, rather than one streaming pass. Simpler to reason
  about correctly than combining per-block CRCs mathematically, at the cost of reading the input
  twice. For typical file sizes this is not the bottleneck; noted here as a deliberate simplicity/
  performance trade-off rather than an oversight.
- **In-memory buffering of compressed blocks before writing the archive.** The block index must
  precede the payloads (see format section), so compressed blocks are held in memory until every
  block finishes, then written sequentially. Fine for realistic file sizes; a truly unbounded-file
  design would need a different (seek-and-backpatch, or two-file) write strategy.

## Testing

`src/test/java/com/jcompress/test/` — dependency-free (no JUnit needed to build or run):

- **`CorrectnessTests`** — round-trips `CompressionEngine`/`DecompressionEngine` directly (no CLI
  process spawning) across: empty input, 1–2 byte input, highly repetitive text, an all-identical-byte
  file, random incompressible binary, a multi-block file under concurrent compression, and a
  deliberately corrupted archive (verifies it's rejected via CRC32/structural checks, not silently
  mis-decoded).
- **`HuffmanStressTest`** — builds a Fibonacci frequency distribution across all 286 literal/length
  symbols (the classic adversarial case for Huffman code length), confirms the length-limiting pass
  keeps every code ≤ 15 bits and the Kraft inequality holds, then round-trips 200,000 randomly
  sequenced symbols through the resulting table.

Run with:

```bash
java -cp out com.jcompress.test.TestRunner
```

Exits non-zero on any failure, so it's usable directly as a CI gate.

## Measured performance

Ratios measured against `gzip -9` (a mature, heavily-tuned DEFLATE implementation) as a sanity
baseline — not a target to beat, just a way to confirm the algorithm is genuinely working well
rather than merely round-tripping correctly:

| File | Original | JCompress | Ratio | gzip -9 | gzip ratio |
|---|---|---|---|---|---|
| Repetitive text | 2,250,000 B | 8,377 B | 99.63% | 6,636 B | 99.71% |
| Pseudo-English text | 2,837,480 B | 504,967 B | 82.20% | 467,686 B | 83.52% |
| Mixed-entropy binary | 1,500,000 B | 1,093,819 B | 27.08% | 1,092,849 B | 27.14% |
| Random binary | 2,000,000 B | 2,000,074 B | STORED fallback, ~0% | 2,000,339 B | ~0% |

Within a few points of gzip across the board — good evidence the from-scratch match finder and
entropy coder are competitive, not just correct.

**On multithreading:** correctness was verified in an environment with a single CPU core available
— 1-thread and 8-thread runs on the same 36 MB file produced byte-identical, valid archives,
confirming the parallel block pipeline is deterministic and correct regardless of core count. Actual
wall-clock speedup from `--threads` was not benchmarked in that environment for lack of real
parallelism to measure; on genuine multi-core hardware it should scale close to linearly up to the
block count, since blocks are fully independent.

## Limitations and possible extensions

- **Single file in, single archive out.** The container format's block-index design would extend
  cleanly to multiple named entries per archive (a real "add a directory" feature) without changing
  the core block codec — that's the natural next step if multi-file archiving is needed.
- **LZ77 window doesn't cross block boundaries** (see trade-offs above).
- **No password protection / encryption** — this is a compression format, not an archive-with-security
  format; layering AES-GCM over the final container would be a separate, orthogonal concern.
- **Two-pass I/O on compression** (one pass for CRC32, one for block reads) — fine for typical files,
  see trade-offs above for the reasoning.
