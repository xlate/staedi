package io.xlate.edi.internal.schema.sef;

import java.util.ArrayList;
import java.util.List;

/**
 * A loop or segment as it appears in a SEF transaction set.
 */
class SEFNode {

    static final String HIERARCHICAL_LEVEL = "HL";

    final boolean loop;
    final List<SEFNode> children = new ArrayList<>();
    /** Identifier given to a loop, may be empty */
    String id = "";
    /** Segment tag, or that of the first segment for a loop */
    String tag;
    int minOccurs;
    int maxOccurs = 1;
    char userRequirement = ' ';
    int mask;
    int ordinal;
    int position;
    SEFRecord source;
    private SEFStandardNode standard;

    SEFNode(boolean loop) {
        this.loop = loop;
    }

    void setStandard(SEFStandardNode standard) {
        this.standard = standard;
    }

    SEFStandardNode getStandard() {
        standard = standard.resolve();
        return standard;
    }

    /**
     * The mandatory requirement of the standard takes precedence over a user
     * requirement of "not used".
     */
    boolean isUsed() {
        return userRequirement != '.' || minOccurs > 0;
    }

    /**
     * A guideline may nest the loops for each hierarchical level, but the
     * standard has a single loop for all levels, with the HL segment giving the
     * parent of each. Move the nested loops to follow the loop containing them,
     * making them alternates of it.
     */
    static List<SEFNode> flattenHierarchy(List<SEFNode> nodes) {
        List<SEFNode> flattened = new ArrayList<>(nodes.size());

        for (SEFNode node : nodes) {
            flattened.add(node);

            if (node.loop) {
                List<SEFNode> content = flattenHierarchy(node.children);
                node.children.clear();

                for (SEFNode child : content) {
                    if (node.isHierarchicalLevel() && child.isHierarchicalLevel()) {
                        child.nestedWithin(node);
                        flattened.add(child);
                    } else {
                        node.children.add(child);
                    }
                }
            }
        }

        return flattened;
    }

    private boolean isHierarchicalLevel() {
        return loop && HIERARCHICAL_LEVEL.equals(tag);
    }

    private void nestedWithin(SEFNode parent) {
        if (!parent.isUsed()) {
            userRequirement = '.';
            minOccurs = 0;
        } else if (parent.minOccurs == 0 && parent.userRequirement != '!') {
            // Only required when the parent is present, which the flat structure can not express
            minOccurs = 0;
            userRequirement = userRequirement == '!' ? ' ' : userRequirement;
        }

        maxOccurs = (int) Math.min((long) maxOccurs * parent.maxOccurs, Integer.MAX_VALUE);
    }
}
