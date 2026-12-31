package io.xlate.edi.internal.schema.sef;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.xlate.edi.schema.EDIReference;

/**
 * A loop or segment of the standard, merged from the alternate definitions in
 * a guideline. For example, a guideline may define one N1 loop for the "Bill
 * To" and another for the "Ship To", where the standard has a single N1 loop.
 */
class SEFStandardNode {
    final boolean loop;
    final String tag;
    final Set<String> loopIds = new TreeSet<>();
    final SEFRecord source;
    int minOccurs;
    int maxOccurs;
    List<SEFStandardNode> children;
    EDIReference reference;

    private int position;
    private SEFStandardNode mergedTo;

    private SEFStandardNode(SEFNode node, SEFLimits limits, SEFRecord source) {
        this.loop = node.loop;
        this.tag = node.tag;
        this.loopIds.add(node.id);
        this.source = node.source;
        this.minOccurs = node.minOccurs;
        this.maxOccurs = node.maxOccurs;
        this.position = node.position;
        this.children = merge(node.children, limits, source);
    }

    /**
     * Merge the consecutive nodes that are alternates of each other. SEF
     * requires alternates to be consecutive, whereas a standard can not have
     * consecutive loops or segments with the same tag.
     */
    static List<SEFStandardNode> merge(List<SEFNode> nodes, SEFLimits limits, SEFRecord source) {
        List<SEFStandardNode> merged = new ArrayList<>(nodes.size());
        SEFStandardNode previous = null;

        for (SEFNode node : nodes) {
            SEFStandardNode current = new SEFStandardNode(node, limits, source);
            node.setStandard(current);

            if (previous != null && previous.isAlternate(current)) {
                previous.minOccurs = Math.max(previous.minOccurs, current.minOccurs);
                previous.maxOccurs = (int) Math.min((long) previous.maxOccurs + current.maxOccurs, Integer.MAX_VALUE);
                previous.mergeContent(current, limits, source);
            } else {
                merged.add(current);
                previous = current;
            }
        }

        return merged;
    }

    SEFStandardNode resolve() {
        return mergedTo != null ? mergedTo.resolve() : this;
    }

    private boolean isAlternate(SEFStandardNode other) {
        return loop == other.loop && tag.equals(other.tag);
    }

    private void mergeContent(SEFStandardNode other, SEFLimits limits, SEFRecord source) {
        other.mergedTo = this;
        loopIds.addAll(other.loopIds);

        if (loop) {
            mergeChildren(other.children, limits, source);
        }
    }

    /**
     * Merge the content of an alternate loop, keeping the order of both. The
     * position numbers, relative to the start of each loop, place anything not
     * present in this loop. Content is only mandatory when that is true of
     * every alternate.
     */
    private void mergeChildren(List<SEFStandardNode> others, SEFLimits limits, SEFRecord source) {
        final int base = children.get(0).position;
        final int otherBase = others.get(0).position;
        final Set<SEFStandardNode> present = new HashSet<>();
        int index = 0;

        for (SEFStandardNode other : others) {
            other.position += base - otherBase;
            limits.addComparisons(children.size() - index, source);
            int match = findAlternate(other, index);

            if (match < 0) {
                while (index < children.size() && children.get(index).position < other.position) {
                    index++;
                }
                other.minOccurs = 0;
                children.add(index, other);
            } else {
                index = match;
                SEFStandardNode child = children.get(match);
                child.minOccurs = Math.min(child.minOccurs, other.minOccurs);
                child.maxOccurs = Math.max(child.maxOccurs, other.maxOccurs);
                child.mergeContent(other, limits, source);
            }

            present.add(children.get(index));
            index++;
        }

        children.stream()
                .filter(child -> !present.contains(child))
                .forEach(child -> child.minOccurs = 0);
    }

    private int findAlternate(SEFStandardNode other, int start) {
        int first = -1;

        for (int i = start; i < children.size(); i++) {
            SEFStandardNode child = children.get(i);

            if (child.isAlternate(other)) {
                if (child.position == other.position) {
                    return i;
                }
                if (first < 0) {
                    first = i;
                }
            }
        }

        return first;
    }
}
