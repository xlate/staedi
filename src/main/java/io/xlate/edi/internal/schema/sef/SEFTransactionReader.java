package io.xlate.edi.internal.schema.sef;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the loops and segments of one record from the .SETS section.
 */
class SEFTransactionReader {

    // Defined by the control schema
    private static final Set<String> CONTROL_SEGMENTS = new HashSet<>(Arrays.asList("ST", "SE", "UNH", "UNT"));
    private static final int DEFAULT_INCREMENT = 10;

    private final SEFRecord in;
    private final boolean loopSequence;
    private final SEFNode root = new SEFNode(true);
    private final Deque<SEFNode> open = new ArrayDeque<>();

    /** Ordinal number of the previous segment, or loop when they are numbered */
    private int ordinal = 0;
    private int position = 0;
    private int increment = DEFAULT_INCREMENT;

    /**
     * @param loopSequence
     *            true when loops have ordinal and position numbers, and positions
     *            continue from one table to the next
     */
    SEFTransactionReader(SEFRecord in, boolean loopSequence) {
        this.in = in;
        this.loopSequence = loopSequence;
    }

    List<SEFNode> read() {
        open.push(root);

        while (in.hasNext()) {
            readNext();
        }

        if (open.size() > 1) {
            throw in.error("Loop is not closed");
        }

        return root.children;
    }

    private void readNext() {
        switch (in.peek()) {
        case '^':
            in.next();
            startTable();
            break;
        case '+':
        case '-':
            increment = in.next() == '-' ? -in.readNumber() : in.readNumber();
            break;
        case '@':
            // Precedes a loop having an ordinal number of its own
            in.next();
            ordinal = in.readNumber() - 1;
            break;
        case '{':
            startLoop();
            break;
        case '}':
            endLoop();
            break;
        case '[':
            readSegment();
            break;
        default:
            throw in.unexpected();
        }
    }

    private void startTable() {
        if (!loopSequence) {
            position = 0;
            increment = DEFAULT_INCREMENT;
        }
    }

    private void startLoop() {
        SEFNode parent = open.peek();

        if (parent != root && parent.children.isEmpty()) {
            throw in.error("Loop must begin with a segment");
        }

        if (open.size() > SEFLimits.MAX_DEPTH) {
            throw in.error("Loops are nested more than " + SEFLimits.MAX_DEPTH + " levels deep");
        }

        if (loopSequence) {
            ordinal++;
            position += increment;
        }

        in.require('{');
        SEFNode loop = new SEFNode(true);
        loop.source = in;
        loop.id = in.readUntil(":[+-@{}");

        if (in.accept(':')) {
            loop.maxOccurs = in.readMaximum();
        }

        open.push(loop);
    }

    private void endLoop() {
        SEFNode loop = open.peek();

        if (loop == root) {
            throw in.unexpected();
        }

        if (loop.children.isEmpty()) {
            throw in.error("Loop does not contain any segments");
        }

        in.require('}');
        open.pop();
        open.peek().children.add(loop);
    }

    private void readSegment() {
        SEFNode segment = new SEFNode(false);
        in.require('[');
        segment.userRequirement = in.readUserRequirement();
        segment.tag = in.readName("*@,]");
        segment.mask = in.accept('*') ? in.readNumber() : 0;
        segment.ordinal = in.accept('@') ? in.readNumber() : ordinal + 1;
        segment.minOccurs = in.readRequirement();
        segment.maxOccurs = in.accept(',') ? in.readMaximum() : 1;
        in.require(']');
        segment.source = in;

        ordinal = segment.ordinal;
        position += increment;
        segment.position = position;

        SEFNode parent = open.peek();

        if (parent != root) {
            if (parent.children.isEmpty()) {
                setLoopRequirement(parent, segment);
            }
            parent.children.add(segment);
        } else if (!CONTROL_SEGMENTS.contains(segment.tag)) {
            parent.children.add(segment);
        }
    }

    /**
     * The requirement of the first segment is that of the loop, the segment
     * itself is always mandatory.
     */
    private static void setLoopRequirement(SEFNode loop, SEFNode first) {
        loop.tag = first.tag;
        loop.minOccurs = first.minOccurs;
        loop.userRequirement = first.userRequirement;
        loop.position = first.position;
        first.minOccurs = 1;
        first.maxOccurs = 1;
        first.userRequirement = ' ';
    }
}
