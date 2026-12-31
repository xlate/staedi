package io.xlate.edi.internal.schema;

import java.util.IdentityHashMap;
import java.util.Map;

import io.xlate.edi.schema.EDIComplexType;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDIType;

/**
 * Limits the size of a single schema. Types are repeated everywhere they are
 * used when validating, which allows a very small schema to describe a structure
 * too large to be held in memory, or one without an end.
 */
public class SchemaLimits {

    /** Loops, segments, elements, and components, counted everywhere they are used */
    public static final int MAX_ITEMS = 250_000;
    /** Types within one another, including loops */
    static final int MAX_DEPTH = 200;

    /** Size of a type, including everything within it */
    private static class Size {
        long items = 1;
        int depth = 1;
    }

    private final Map<EDIType, Size> sizes = new IdentityHashMap<>();
    private long added = 0;
    private int openLoops = 0;

    /**
     * Count items that are created by the reader rather than being present
     * individually in the schema.
     */
    public void addItems(long count) {
        added += count;
        checkItems(added);
    }

    /**
     * Loops are read recursively, and not every XML parser limits how deep they
     * may be nested.
     */
    public void startLoop() {
        checkDepth(++openLoops);
    }

    public void endLoop() {
        openLoops--;
    }

    /**
     * Check the structure that results from repeating each type everywhere it is
     * used. The size of each type is only determined once.
     */
    public void checkSize(EDIType root) {
        getSize(root, 1);
    }

    private Size getSize(EDIType type, int level) {
        Size size = sizes.get(type);

        if (size == null) {
            // A type containing itself always reaches the limit
            checkDepth(level);
            size = new Size();

            if (type instanceof EDIComplexType) {
                for (EDIReference reference : ((EDIComplexType) type).getReferences()) {
                    Size child = getSize(reference.getReferencedType(), level + 1);
                    size.items += child.items;
                    size.depth = Math.max(size.depth, child.depth + 1);
                    checkItems(size.items);
                }
            }

            sizes.put(type, size);
        }

        checkDepth(level + size.depth - 1);
        return size;
    }

    private static void checkItems(long items) {
        if (items > MAX_ITEMS) {
            throw StaEDISchemaFactory.schemaException("Schema has more than " + MAX_ITEMS + " loops, segments, and elements");
        }
    }

    private static void checkDepth(int depth) {
        if (depth > MAX_DEPTH) {
            throw StaEDISchemaFactory.schemaException("Schema types are nested more than " + MAX_DEPTH
                    + " levels deep, or a type contains itself");
        }
    }
}
