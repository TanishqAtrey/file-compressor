package com.jcompress.lz77;

/** A single LZ77 output unit: either a literal byte, or a length/distance back-reference. */
public final class Token {

    public final boolean isMatch;
    public final int literal;   // valid when !isMatch, 0..255
    public final int length;    // valid when isMatch
    public final int distance;  // valid when isMatch

    private Token(boolean isMatch, int literal, int length, int distance) {
        this.isMatch = isMatch;
        this.literal = literal;
        this.length = length;
        this.distance = distance;
    }

    public static Token literal(int byteValue) {
        return new Token(false, byteValue, 0, 0);
    }

    public static Token match(int length, int distance) {
        return new Token(true, 0, length, distance);
    }
}
