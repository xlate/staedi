package io.xlate.edi.internal.schema.sef;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.xlate.edi.internal.schema.ElementPosition;
import io.xlate.edi.internal.schema.implementation.CompositeImpl;
import io.xlate.edi.internal.schema.implementation.ElementImpl;
import io.xlate.edi.internal.schema.implementation.DiscriminatorImpl;
import io.xlate.edi.internal.schema.implementation.LoopImpl;
import io.xlate.edi.internal.schema.implementation.SegmentImpl;
import io.xlate.edi.schema.EDIComplexType;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.implementation.Discriminator;
import io.xlate.edi.schema.implementation.EDITypeImplementation;

/**
 * Builds the implementation of a transaction set from the user requirements,
 * masks, and code sets of a SEF guideline. The standard must be built first.
 */
class SEFImplementationBuilder {

    private final String transactionSet;
    private final Function<EDIType, SEFStructure> structures;
    private final Function<String, SEFElement> dictionary;
    private final Function<String, SEFCodes> codes;
    private final Set<String> ignored;
    private final SEFLimits limits;
    private boolean guideline = false;

    SEFImplementationBuilder(String transactionSet,
            Function<EDIType, SEFStructure> structures,
            Function<String, SEFElement> dictionary,
            Function<String, SEFCodes> codes,
            Set<String> ignored,
            SEFLimits limits) {
        this.transactionSet = transactionSet;
        this.structures = structures;
        this.dictionary = dictionary;
        this.codes = codes;
        this.ignored = ignored;
        this.limits = limits;
    }

    /**
     * @return true when the sequences built differ from the standard
     */
    boolean isGuideline() {
        return guideline;
    }

    List<EDITypeImplementation> buildSequence(List<SEFNode> nodes) {
        List<EDITypeImplementation> sequence = new ArrayList<>(nodes.size());

        int start = 0;

        while (start < nodes.size()) {
            SEFStandardNode standard = nodes.get(start).getStandard();
            int end = start + 1;

            while (end < nodes.size() && nodes.get(end).getStandard() == standard) {
                end++;
            }

            sequence.addAll(buildAlternates(nodes.subList(start, end), standard.reference));
            start = end;
        }

        return sequence;
    }

    private List<EDITypeImplementation> buildAlternates(List<SEFNode> alternates, EDIReference standard) {
        List<SEFNode> used = alternates.stream().filter(SEFNode::isUsed).collect(Collectors.toList());
        used.forEach(this::checkRequirement);

        if (alternates.size() > 1 || used.isEmpty()) {
            guideline = true;
        }

        List<List<EDITypeImplementation>> elements = new ArrayList<>(used.size());

        for (SEFNode node : used) {
            SEFNode segment = node.loop ? node.children.get(0) : node;
            elements.add(buildElements(segment));
        }

        Discriminator[] discriminators = new Discriminator[used.size()];

        if (used.size() > 1 && !findDiscriminators(elements, discriminators, used.get(0).source)) {
            ignored.add("alternates of " + used.get(0).tag + " not identified by distinct codes");
            return Collections.singletonList(buildDefault(standard, 0, used.get(0).source));
        }

        List<EDITypeImplementation> implementations = new ArrayList<>(used.size());

        for (int i = 0; i < used.size(); i++) {
            SEFNode node = used.get(i);

            if (node.loop) {
                implementations.add(buildLoop(node, standard, discriminators[i], elements.get(i), used.size() > 1 ? i + 1 : 0));
            } else {
                implementations.add(buildSegment(node, standard, discriminators[i], elements.get(i)));
            }
        }

        return implementations;
    }

    /**
     * Report a mandatory segment or loop that the guideline does not use, which
     * is still required.
     */
    private void checkRequirement(SEFNode node) {
        if (node.userRequirement == '.') {
            ignored.add("mandatory " + (node.loop ? "loop " : "segment ") + node.tag + " marked as not used");
        }
    }

    private LoopImpl buildLoop(SEFNode node,
                               EDIReference standard,
                               Discriminator discriminator,
                               List<EDITypeImplementation> elements,
                               int number) {

        final EDIComplexType type = (EDIComplexType) standard.getReferencedType();
        final SEFNode first = node.children.get(0);

        List<EDITypeImplementation> sequence = new ArrayList<>(node.children.size());
        // The loop has the discriminator, not its first segment
        sequence.add(buildSegment(first, first.getStandard().reference, null, elements));
        sequence.addAll(buildSequence(node.children.subList(1, node.children.size())));

        String code = node.id;

        if (code.isEmpty()) {
            code = number > 0 ? type.getCode() + '-' + number : type.getCode();
        }

        LoopImpl loop = new LoopImpl(minOccurs(node), node.maxOccurs, code, type.getId(), discriminator, sequence, null, null);
        loop.setStandardReference(standard);
        return loop;
    }

    private SegmentImpl buildSegment(SEFNode node,
                                     EDIReference standard,
                                     Discriminator discriminator,
                                     List<EDITypeImplementation> elements) {

        SegmentImpl segment = new SegmentImpl(minOccurs(node), node.maxOccurs, node.tag, node.tag, discriminator, elements, null, null);
        segment.setStandardReference(standard);
        return segment;
    }

    private int minOccurs(SEFNode node) {
        if (node.userRequirement == '!' && node.minOccurs == 0) {
            guideline = true;
            return 1;
        }

        return node.minOccurs;
    }

    // Elements

    private List<EDITypeImplementation> buildElements(SEFNode segment) {
        EDIComplexType type = (EDIComplexType) segment.getStandard().reference.getReferencedType();
        SEFStructure structure = structures.apply(type);
        String inTransaction = transactionSet + '/' + segment.ordinal + "///";
        String inSegment = "//" + segment.tag + "//";

        return buildElements(type, structure, segment.mask, segment.source, new String[] { inTransaction, inSegment });
    }

    /**
     * Unused elements are null in the sequence.
     *
     * @param prefixes
     *            the beginnings of the locations where code sets may be attached,
     *            to be followed by the ordinal number of an element
     */
    private List<EDITypeImplementation> buildElements(EDIComplexType type,
                                                      SEFStructure structure,
                                                      int maskNumber,
                                                      SEFRecord referrer,
                                                      String[] prefixes) {

        final List<SEFStructure.MaskEntry> mask = structure.getMask(maskNumber, referrer);
        final List<EDITypeImplementation> elements = new ArrayList<>(structure.entries.size());

        if (mask != null) {
            guideline = true;
        }

        for (int i = 0; i < structure.entries.size(); i++) {
            SEFStructure.Entry entry = structure.entries.get(i);
            elements.add(buildElement(entry,
                                      mask != null ? SEFStructure.maskEntry(mask, i) : null,
                                      type.getReferences().get(i),
                                      i + 1,
                                      structure.source,
                                      prefixes));
        }

        return elements;
    }

    private EDITypeImplementation buildElement(SEFStructure.Entry entry,
                                               SEFStructure.MaskEntry mask,
                                               EDIReference standard,
                                               int position,
                                               SEFRecord referrer,
                                               String[] prefixes) {

        if (mask != null) {
            entry = entry.withMask(mask);
        }

        if (entry.userRequirement == '.' || entry.userRequirement == '!') {
            guideline = true;
        }

        if (!entry.isUsed()) {
            return null;
        }

        final int minOccurs = entry.userRequirement == '!' ? 1 : entry.minOccurs;

        if (entry.composite) {
            return buildComposite(entry, standard, position, referrer, prefixes, minOccurs);
        }

        SEFCodes elementCodes = codes.apply(entry.id);
        String[] locations = new String[prefixes.length + 1];

        for (int i = 0; i < prefixes.length; i++) {
            locations[i] = prefixes[i] + entry.ordinal;
        }

        locations[prefixes.length] = "///" + entry.id + '/';

        if (elementCodes.isAttached(locations)) {
            guideline = true;
        }

        if (entry.minLength > -1 || entry.maxLength > -1) {
            guideline = true;
        }

        // The standard may allow other lengths for use elsewhere, so those of the dictionary are always given
        final SEFElement definition = dictionary.apply(entry.id);

        ElementImpl element = new ElementImpl(minOccurs,
                                              entry.maxOccurs,
                                              null,
                                              position,
                                              entry.minLength > -1 ? entry.minLength : definition.minLength,
                                              entry.maxLength > -1 ? entry.maxLength : definition.maxLength,
                                              elementCodes.getValues(locations),
                                              null,
                                              null);
        element.setStandardReference(standard);
        return element;
    }

    private CompositeImpl buildComposite(SEFStructure.Entry entry,
                                         EDIReference standard,
                                         int position,
                                         SEFRecord referrer,
                                         String[] prefixes,
                                         int minOccurs) {

        EDIComplexType type = (EDIComplexType) standard.getReferencedType();
        String[] componentPrefixes = new String[prefixes.length + 1];

        for (int i = 0; i < prefixes.length; i++) {
            componentPrefixes[i] = prefixes[i] + entry.ordinal + '-';
        }

        componentPrefixes[prefixes.length] = "///" + entry.id + '/';

        List<EDITypeImplementation> components =
                buildElements(type, structures.apply(type), entry.mask, referrer, componentPrefixes);

        CompositeImpl composite = new CompositeImpl(minOccurs, entry.maxOccurs, null, position, components, null, null);
        composite.setStandardReference(standard);
        return composite;
    }

    // Discriminators

    /**
     * Find the first element with codes that differ for every alternate, using
     * an optional element only when there is no such mandatory element.
     */
    private boolean findDiscriminators(List<List<EDITypeImplementation>> alternates,
                                       Discriminator[] discriminators,
                                       SEFRecord source) {
        return findDiscriminators(alternates, discriminators, 1, source)
                || findDiscriminators(alternates, discriminators, 0, source);
    }

    private boolean findDiscriminators(List<List<EDITypeImplementation>> alternates,
                                       Discriminator[] discriminators,
                                       int minOccurs,
                                       SEFRecord source) {

        for (int i = 0; i < alternates.get(0).size(); i++) {
            EDITypeImplementation first = alternates.get(0).get(i);
            int components = first instanceof CompositeImpl ? ((CompositeImpl) first).getSequence().size() : 0;

            for (int c = Math.min(components, 1); c <= components; c++) {
                if (setDiscriminators(alternates, discriminators, new ElementPosition(i + 1, c), minOccurs, source)) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean setDiscriminators(List<List<EDITypeImplementation>> alternates,
                                      Discriminator[] discriminators,
                                      ElementPosition position,
                                      int minOccurs,
                                      SEFRecord source) {

        final int elementIndex = position.getElementPosition() - 1;
        final int componentPosition = position.getComponentPosition();
        final Set<String> allCodes = new HashSet<>();
        Set<String> previous = Collections.emptySet();

        for (int i = 0; i < discriminators.length; i++) {
            EDITypeImplementation element = alternates.get(i).get(elementIndex);

            if (element != null && element.getMinOccurs() >= minOccurs && componentPosition > 0) {
                element = ((CompositeImpl) element).getSequence().get(componentPosition - 1);
            }

            if (element == null || element.getMinOccurs() < minOccurs || !(element instanceof ElementImpl)) {
                return false;
            }

            Set<String> values = ((ElementImpl) element).getValueSet();

            limits.addComparisons(values.size(), source);

            // Alternates often share the same codes, so compare neighbors before collecting them
            if (values.isEmpty() || !Collections.disjoint(previous, values)) {
                return false;
            }

            allCodes.addAll(previous);

            if (!Collections.disjoint(allCodes, values)) {
                return false;
            }

            previous = values;
            discriminators[i] = new DiscriminatorImpl(position, values);
        }

        return true;
    }

    // Defaults, the same as the standard

    private EDITypeImplementation buildDefault(EDIReference standard, int position, SEFRecord source) {
        // The standard has the content of every alternate, and may be repeated within each of them
        limits.addItems(1, source);
        EDIType type = standard.getReferencedType();

        if (type.isType(EDIType.Type.ELEMENT)) {
            return new ElementImpl(standard, position);
        }

        List<EDITypeImplementation> sequence = new ArrayList<>();

        for (EDIReference reference : ((EDIComplexType) type).getReferences()) {
            sequence.add(buildDefault(reference, sequence.size() + 1, source));
        }

        switch (type.getType()) {
        case COMPOSITE:
            return new CompositeImpl(standard, position, sequence);
        case SEGMENT:
            return new SegmentImpl(standard, sequence);
        default:
            return new LoopImpl(standard, sequence);
        }
    }
}
