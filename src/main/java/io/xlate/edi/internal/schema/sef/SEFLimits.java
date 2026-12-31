package io.xlate.edi.internal.schema.sef;

import java.util.Collection;

import io.xlate.edi.internal.schema.SchemaLimits;

/**
 * Limits the size of the schema built from a single SEF file. Repeating
 * patterns, shared definitions, and ranges of codes allow a very small file to
 * describe a structure too large to be held in memory.
 */
class SEFLimits {

    /** Loops and patterns within one another */
    static final int MAX_DEPTH = 100;
    /** Loops, segments, elements, and components, counted everywhere they are used */
    static final int MAX_ITEMS = SchemaLimits.MAX_ITEMS;
    /** Codes read from the dictionary and code sets, and the values made from them */
    static final int MAX_CODES = 500_000;
    /** Segments, loops, and codes compared to merge alternates and to tell them apart */
    static final int MAX_COMPARISONS = 50_000_000;
    static final int MAX_IDENTIFIER_LENGTH = 255;

    /** A code longer than this counts as more than one */
    private static final int CODE_LENGTH = 32;

    private long items = 0;
    private long codes = 0;
    private long comparisons = 0;

    void addItems(long count, SEFRecord source) {
        items += count;

        if (items > MAX_ITEMS) {
            throw source.error("Transaction has more than " + MAX_ITEMS + " loops, segments, and elements");
        }
    }

    void addCode(int length, SEFRecord source) {
        codes += 1 + length / CODE_LENGTH;

        if (codes > MAX_CODES) {
            throw source.error("Too many code values");
        }
    }

    void addCodes(Collection<String> values, SEFRecord source) {
        values.forEach(value -> addCode(value.length(), source));
    }

    void addComparisons(int count, SEFRecord source) {
        comparisons += count;

        if (comparisons > MAX_COMPARISONS) {
            throw source.error("Too many comparisons between alternates");
        }
    }
}
