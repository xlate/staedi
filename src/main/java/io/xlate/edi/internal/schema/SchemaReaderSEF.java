package io.xlate.edi.internal.schema;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;

import io.xlate.edi.internal.schema.implementation.TransactionImpl;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.EDISimpleType.Base;
import io.xlate.edi.schema.EDISyntaxRule;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.implementation.EDITypeImplementation;

/**
 * Reads a single transaction set or message from a Standard Exchange Format
 * (SEF) file, as described by version 1.61 of the specification.
 *
 * Alternate definitions of the same loop or segment are merged to form the
 * standard structure. When the file is an implementation guideline, its user
 * requirements, masks, and code sets form the implementation. Value lists and
 * semantic rules are not enforced, and a warning is logged when a file contains
 * them.
 */
class SchemaReaderSEF implements SchemaReader {

    private static final Logger LOGGER = Logger.getLogger(SchemaReaderSEF.class.getName());

    private static final String SETS = ".SETS";
    private static final String SEGS = ".SEGS";
    private static final String COMS = ".COMS";
    private static final String ELMS = ".ELMS";
    private static final String CODES = ".CODES";
    private static final Set<String> DEFINITION_SECTIONS = new HashSet<>(Arrays.asList(SETS, SEGS, COMS, ELMS, CODES));
    private static final Set<String> RULE_SECTIONS = new HashSet<>(Arrays.asList(".VALREFS", ".SEMREFS"));

    // Defined by the control schema
    private static final Set<String> CONTROL_SEGMENTS = new HashSet<>(Arrays.asList("ST", "SE", "UNH", "UNT"));
    private static final int DEFAULT_INCREMENT = 10;

    private static final String USER_REQUIREMENTS = ".!$-&";
    private static final String REQUIREMENTS = "MOFCX";

    private final InputStream stream;
    private final String transactionType;

    private final Map<String, Map<String, SEFRecord>> sections = new HashMap<>();
    private final Map<String, EDIType> types = new HashMap<>(100);
    private final Set<String> ignored = new TreeSet<>();
    private final Set<String> loopIds = new HashSet<>();
    private final Map<String, SEFStructure> definitions = new HashMap<>();
    private final Map<String, SEFElement> elements = new HashMap<>();
    private final Map<String, SEFCodes> codes = new HashMap<>();
    private String agency = "";
    private boolean loopSequence = false;
    private String transactionSet;

    /**
     * @param transactionType
     *            the transaction set or message to read, may be null when the file
     *            defines only one
     */
    SchemaReaderSEF(InputStream stream, String transactionType) {
        this.stream = stream;
        this.transactionType = transactionType;
        DEFINITION_SECTIONS.forEach(name -> sections.put(name, new LinkedHashMap<>()));
    }

    /**
     * References are always set, regardless of the argument, because each type
     * is built from the types to which it refers.
     */
    @Override
    public Map<String, EDIType> readTypes(boolean setReferences) throws EDISchemaException {
        try {
            readSections();
        } catch (IOException e) {
            throw new EDISchemaException("Unable to read SEF stream", e);
        }

        types.put(StaEDISchema.ANY_ELEMENT_ID, SchemaReaderBase.ANY_ELEMENT);
        types.put(StaEDISchema.ANY_COMPOSITE_ID, SchemaReaderBase.ANY_COMPOSITE);
        transactionSet = selectTransaction();
        readTransaction();

        if (!ignored.isEmpty()) {
            LOGGER.warning(() -> "SEF implementation guideline content not enforced: " + String.join(", ", ignored));
        }

        return types;
    }

    // Sections and records

    private void readSections() throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.ISO_8859_1));
        String section = null;
        boolean initialized = false;
        int number = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            number++;
            line = line.trim();

            if (line.isEmpty()) {
                continue;
            }

            // A private section may contain lines beginning with a period and ends only with these records
            final boolean privateData = ".PRIVATE".equals(section)
                    && !".PUBLIC".equals(line)
                    && !line.startsWith(".PRIVATE");

            if (privateData || (initialized && line.charAt(0) == '*')) {
                continue;
            }

            if (line.charAt(0) == '.') {
                section = line.split("[ ,]", 2)[0];

                if (!initialized && !".VER".equals(section) && !".INI".equals(section)) {
                    throw SEFRecord.error("SEF file must begin with .VER or .INI", number, 1);
                }

                if (".STD".equals(section)) {
                    readStandardOptions(line, number);
                }
            } else if (".INI".equals(section)) {
                if (!initialized) {
                    initialized = true;
                    readInitialization(line, number);
                }
            } else if (DEFINITION_SECTIONS.contains(section)) {
                readDefinition(section, line, number);
            } else if (RULE_SECTIONS.contains(section)) {
                ignored.add(section);
            }
        }

        if (!initialized) {
            throw SEFRecord.error("SEF file does not contain an .INI record", number, 1);
        }
    }

    private void readStandardOptions(String line, int number) {
        List<String> options = Arrays.asList(line.substring(".STD".length()).trim().split(","));

        if (options.contains("FX")) {
            throw SEFRecord.error("Fixed-length standards (.STD ,FX) are not supported", number, 1);
        }

        loopSequence = options.contains("LS");
    }

    private void readInitialization(String line, int number) {
        String[] fields = line.split(",", 6);
        agency = fields.length > 3 ? fields[3] : "";

        // X12, its TDCC predecessor, and EDIFACT
        if (!Arrays.asList("X", "T", "UN").contains(agency)) {
            throw SEFRecord.error("Unsupported SEF responsible agency code [" + agency + ']', number, 1);
        }
    }

    private void readDefinition(String section, String line, int number) {
        int delimiter = line.indexOf('=');

        if (delimiter < 1) {
            throw SEFRecord.error("Expected '=' in " + section + " record", number, 1);
        }

        // The last of any duplicate definitions takes precedence
        sections.get(section).put(line.substring(0, delimiter), new SEFRecord(line, number, delimiter + 1));
    }

    private String selectTransaction() {
        final Map<String, SEFRecord> sets = sections.get(SETS);

        if (transactionType != null) {
            if (!sets.containsKey(transactionType)) {
                throw StaEDISchemaFactory.schemaException("SEF file does not define transaction type [" + transactionType
                        + "], available: " + sets.keySet());
            }

            return transactionType;
        }

        if (sets.size() != 1) {
            throw StaEDISchemaFactory.schemaException("SEF file must define exactly one transaction unless "
                    + "the transaction type is given, available: " + sets.keySet());
        }

        return sets.keySet().iterator().next();
    }

    // Transaction sets, loops, and segments

    private void readTransaction() {
        List<SEFNode> nodes = SEFNode.flattenHierarchy(readNodes(sections.get(SETS).get(transactionSet)));
        allowGuideline(nodes);
        List<EDIReference> references = new ArrayList<>();
        SEFStandardNode.merge(nodes).forEach(node -> references.add(buildStandard(node)));

        StructureType standard = new StructureType(StaEDISchema.TRANSACTION_ID,
                                                   EDIType.Type.TRANSACTION,
                                                   StaEDISchema.TRANSACTION_ID,
                                                   references,
                                                   Collections.emptyList(),
                                                   null,
                                                   null);
        types.put(StaEDISchema.TRANSACTION_ID, standard);

        SEFImplementationBuilder builder = new SEFImplementationBuilder(transactionSet,
                                                                        this::getStructure,
                                                                        elements::get,
                                                                        this::getCodes,
                                                                        ignored);
        List<EDITypeImplementation> sequence = builder.buildSequence(nodes);

        if (builder.isGuideline()) {
            TransactionImpl implementation = new TransactionImpl(StaEDISchema.IMPLEMENTATION_ID,
                                                                 StaEDISchema.TRANSACTION_ID,
                                                                 sequence);
            implementation.setStandardReference(new Reference(standard, 1, 1));
            types.put(StaEDISchema.IMPLEMENTATION_ID, implementation);
        }
    }

    /**
     * A type in the standard is shared by every location using it. Before the
     * standard is built, extend the definitions to allow what the guideline
     * allows at any location. The implementation has the limits of each.
     */
    private void allowGuideline(List<SEFNode> nodes) {
        for (SEFNode node : nodes) {
            if (node.isUsed()) {
                if (node.loop) {
                    allowGuideline(node.children);
                } else {
                    allowGuideline(getDefinition(SEGS, node.tag, node.record), node.mask, node.record);
                }
            }
        }
    }

    private void allowGuideline(SEFStructure structure, int maskNumber, SEFRecord referrer) {
        List<SEFStructure.MaskEntry> mask = structure.getMask(maskNumber, referrer);

        for (int i = 0; i < structure.entries.size(); i++) {
            SEFStructure.Entry entry = structure.entries.get(i);
            SEFStructure.Entry used = mask != null ? entry.withMask(mask.get(i)) : entry;
            entry.standardMinOccurs = Math.min(entry.standardMinOccurs, used.minOccurs);

            if (used.isUsed()) {
                entry.standardMaxOccurs = Math.max(entry.standardMaxOccurs, used.maxOccurs);

                if (entry.composite) {
                    allowGuideline(getDefinition(COMS, entry.id, structure.record), used.mask, structure.record);
                } else {
                    getElementDefinition(entry.id, structure.record).allow(used.minLength, used.maxLength);
                }
            }
        }
    }

    /**
     * Definition of a segment or composite already read for the standard.
     */
    private SEFStructure getStructure(EDIType type) {
        return definitions.get((type.isType(EDIType.Type.SEGMENT) ? SEGS : COMS) + type.getId());
    }

    private List<SEFNode> readNodes(SEFRecord in) {
        final Deque<SEFNode> open = new ArrayDeque<>();
        final SEFNode root = new SEFNode(true);
        open.push(root);

        int ordinal = 0;
        int position = 0;
        int increment = DEFAULT_INCREMENT;

        while (in.hasNext()) {
            final SEFNode parent = open.peek();

            switch (in.peek()) {
            case '^':
                in.next();
                if (!loopSequence) {
                    position = 0;
                    increment = DEFAULT_INCREMENT;
                }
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
                if (parent != root && parent.children.isEmpty()) {
                    throw in.error("Loop must begin with a segment");
                }
                if (loopSequence) {
                    ordinal++;
                    position += increment;
                }
                open.push(readLoopStart(in));
                break;
            case '}':
                if (parent == root) {
                    throw in.unexpected();
                }
                if (parent.children.isEmpty()) {
                    throw in.error("Loop does not contain any segments");
                }
                in.next();
                open.pop();
                open.peek().children.add(parent);
                break;
            case '[':
                SEFNode segment = readSegmentReference(in, ordinal + 1);
                ordinal = segment.ordinal;
                position += increment;
                segment.position = position;
                addSegment(parent, segment, parent == root);
                break;
            default:
                throw in.unexpected();
            }
        }

        if (open.size() > 1) {
            throw in.error("Loop is not closed");
        }

        return root.children;
    }

    private static void addSegment(SEFNode parent, SEFNode segment, boolean topLevel) {
        if (topLevel) {
            if (!CONTROL_SEGMENTS.contains(segment.tag)) {
                parent.children.add(segment);
            }
            return;
        }

        if (parent.children.isEmpty()) {
            // The requirement of the first segment is that of the loop, the segment itself is always mandatory
            parent.tag = segment.tag;
            parent.minOccurs = segment.minOccurs;
            parent.userRequirement = segment.userRequirement;
            parent.position = segment.position;
            segment.minOccurs = 1;
            segment.maxOccurs = 1;
            segment.userRequirement = ' ';
        }

        parent.children.add(segment);
    }

    private static SEFNode readLoopStart(SEFRecord in) {
        SEFNode loop = new SEFNode(true);
        in.require('{');
        loop.id = in.readUntil(":[+-@{}");

        if (in.accept(':')) {
            loop.maxOccurs = in.readMaximum();
        }

        return loop;
    }

    private static SEFNode readSegmentReference(SEFRecord in, int nextOrdinal) {
        SEFNode segment = new SEFNode(false);
        in.require('[');
        segment.userRequirement = readUserRequirement(in);
        segment.tag = in.readName("*@,]");
        segment.mask = in.accept('*') ? in.readNumber() : 0;
        segment.ordinal = in.accept('@') ? in.readNumber() : nextOrdinal;
        segment.minOccurs = readRequirement(in);
        segment.maxOccurs = in.accept(',') ? in.readMaximum() : 1;
        in.require(']');
        segment.record = in;
        return segment;
    }

    private EDIReference buildStandard(SEFStandardNode node) {
        final EDIType type;

        if (node.loop) {
            String id = uniqueLoopId(node);
            List<EDIReference> references = new ArrayList<>(node.children.size());
            node.children.forEach(child -> references.add(buildStandard(child)));
            // HL01 identifies the level and HL02 identifies its parent
            final boolean hierarchical = SEFNode.HIERARCHICAL_LEVEL.equals(node.tag);
            type = new LoopType(id,
                                references,
                                Collections.emptyList(),
                                hierarchical ? new ElementPosition(1, 0) : null,
                                hierarchical ? new ElementPosition(2, 0) : null,
                                null,
                                null);
            types.put(id, type);
        } else {
            type = getSegment(node.tag, node.record);
        }

        node.reference = reference(type, node.minOccurs, node.maxOccurs);
        return node.reference;
    }

    /**
     * Loops usually have no identifier of their own in SEF, and all types share
     * a single name space, so the identifier is derived from the first segment.
     * The same is done for a loop merged from others having different identifiers.
     */
    private String uniqueLoopId(SEFStandardNode loop) {
        String base = loop.loopIds.size() == 1 ? loop.loopIds.iterator().next() : "";

        if (base.isEmpty()) {
            base = loop.tag + "_LOOP";
        } else if (sections.get(SEGS).containsKey(base) || sections.get(COMS).containsKey(base)) {
            base = base + "_LOOP";
        }

        String id = base;

        for (int i = 2; !loopIds.add(id); i++) {
            id = base + '_' + i;
        }

        return id;
    }

    private EDIType getSegment(String tag, SEFRecord referrer) {
        return types.containsKey(tag) ? types.get(tag) : readStructure(SEGS, tag, EDIType.Type.SEGMENT, referrer);
    }

    // Segment and composite dictionaries

    private EDIType readStructure(String section, String id, EDIType.Type type, SEFRecord referrer) {
        SEFStructure definition = getDefinition(section, id, referrer);
        List<EDIReference> references = new ArrayList<>(definition.entries.size());

        for (SEFStructure.Entry entry : definition.entries) {
            final EDIType target;

            if (!entry.composite) {
                target = getElement(entry.id, definition.record);
            } else if (types.containsKey(entry.id)) {
                target = types.get(entry.id);
            } else {
                target = readStructure(COMS, entry.id, EDIType.Type.COMPOSITE, definition.record);
            }

            references.add(reference(target, entry.standardMinOccurs, entry.standardMaxOccurs));
        }

        StructureType structure = new StructureType(id, type, id, references, definition.syntaxRules, null, null);
        types.put(id, structure);
        return structure;
    }

    private SEFStructure getDefinition(String section, String id, SEFRecord referrer) {
        SEFStructure definition = definitions.get(section + id);

        if (definition == null) {
            SEFRecord in = requireDefinition(section, id, referrer);
            definition = new SEFStructure(id, in);
            readEntries(in, section, definition.entries);
            definition.assignOrdinals();

            if (in.accept('+')) {
                while (in.hasNext() && in.peek() != ',') {
                    definition.syntaxRules.add(readSyntaxRule(in, definition.entries.size()));
                }
            }

            while (in.hasNext()) {
                in.require(',');
                definition.masks.add(SEFStructure.readMask(in, definition.entries.size()));
            }

            definitions.put(section + id, definition);
        }

        return definition;
    }

    private void readEntries(SEFRecord in, String section, List<SEFStructure.Entry> entries) {
        while (in.hasNext()) {
            if (in.peek() == '[') {
                entries.add(readEntry(in, section));
            } else if (in.accept('{')) {
                int count = in.readNumber();
                List<SEFStructure.Entry> pattern = new ArrayList<>();
                readEntries(in, section, pattern);
                in.require('}');

                if ((long) count * pattern.size() + entries.size() > 999) {
                    throw in.error("Too many elements in repeating pattern");
                }

                for (int i = 0; i < count; i++) {
                    pattern.forEach(entry -> entries.add(new SEFStructure.Entry(entry)));
                }
            } else {
                return;
            }
        }
    }

    private SEFStructure.Entry readEntry(SEFRecord in, String section) {
        SEFStructure.Entry entry = new SEFStructure.Entry();
        in.require('[');
        entry.userRequirement = readUserRequirement(in);
        entry.id = in.readName("*@;,]");
        entry.composite = SEGS.equals(section) && sections.get(COMS).containsKey(entry.id);
        entry.mask = in.accept('*') ? in.readNumber() : 0;
        entry.ordinal = in.accept('@') ? in.readNumber() : 0;

        if (in.accept(';')) {
            entry.setLengths(in.readUntil(",]"), in);
        }

        entry.minOccurs = readRequirement(in);
        entry.maxOccurs = in.accept(',') ? in.readMaximum() : 1;
        entry.standardMinOccurs = entry.minOccurs;
        entry.standardMaxOccurs = entry.maxOccurs;
        in.require(']');
        return entry;
    }

    private EDISyntaxRule readSyntaxRule(SEFRecord in, int elementCount) {
        final EDISyntaxRule.Type type;
        final List<Integer> positions = new ArrayList<>(5);
        final char code = in.next();

        switch (code) {
        case 'P':
            type = EDISyntaxRule.Type.PAIRED;
            break;
        case 'R':
            type = EDISyntaxRule.Type.REQUIRED;
            break;
        case 'E':
            type = EDISyntaxRule.Type.EXCLUSION;
            break;
        case 'C':
            type = EDISyntaxRule.Type.CONDITIONAL;
            break;
        case 'L':
            type = EDISyntaxRule.Type.LIST;
            break;
        case 'D':
            type = readDependencyType(in);
            break;
        default:
            throw in.error("Unknown syntax rule [" + code + ']');
        }

        if (code == 'D') {
            // Positions such as 010 and 020 are those of the first and second elements
            in.require('(');

            do {
                int position = in.readNumber();

                if (position % 10 != 0) {
                    throw in.error("Invalid dependency note position [" + position + ']');
                }

                positions.add(position / 10);
            } while (in.accept(','));

            in.require(')');
        } else {
            String digits = in.readDigits();

            if (digits.length() % 2 != 0) {
                throw in.error("Invalid syntax rule positions [" + digits + ']');
            }

            for (int i = 0; i < digits.length(); i += 2) {
                positions.add(Integer.valueOf(digits.substring(i, i + 2)));
            }
        }

        for (Integer position : positions) {
            if (position < 1 || position > elementCount) {
                throw in.error("Syntax rule position " + position + " does not exist");
            }
        }

        return new SyntaxRestriction(type, positions);
    }

    private static EDISyntaxRule.Type readDependencyType(SEFRecord in) {
        final char number = in.next();

        switch (number) {
        case '1':
            return EDISyntaxRule.Type.SINGLE;
        case '2':
            return EDISyntaxRule.Type.PAIRED;
        case '3':
            return EDISyntaxRule.Type.REQUIRED;
        case '4':
            return EDISyntaxRule.Type.EXCLUSION;
        case '5':
            return EDISyntaxRule.Type.CONDITIONAL;
        case '6':
            return EDISyntaxRule.Type.LIST;
        case '7':
            return EDISyntaxRule.Type.FIRSTONLY;
        default:
            throw in.error("Unknown dependency note [D" + number + ']');
        }
    }

    // Element dictionary

    private EDIType getElement(String id, SEFRecord referrer) {
        // Prefixed and padded because identifiers such as '1' would otherwise be the same as segment 'E1'
        final String typeId = "E" + ("0000" + id).substring(Math.min(id.length(), 4));

        if (types.containsKey(typeId)) {
            return types.get(typeId);
        }

        SEFElement definition = getElementDefinition(id, referrer);
        String typeCode = definition.typeCode;
        Base base = elementBase(typeCode, sections.get(ELMS).get(id));
        int scale = -1;

        if (base == Base.NUMERIC) {
            scale = typeCode.length() > 1 ? typeCode.charAt(1) - '0' : 0;
        }

        ElementType element = new ElementType(typeId,
                                              base,
                                              scale,
                                              id,
                                              id.matches("\\d{1,9}") ? Integer.parseInt(id) : -1,
                                              definition.standardMinLength,
                                              definition.standardMaxLength,
                                              getCodes(id).getStandardValues(),
                                              Collections.emptyList(),
                                              null,
                                              null);
        types.put(typeId, element);
        return element;
    }

    private SEFElement getElementDefinition(String id, SEFRecord referrer) {
        SEFElement definition = elements.get(id);

        if (definition == null) {
            definition = new SEFElement(requireDefinition(ELMS, id, referrer));
            elements.put(id, definition);
        }

        return definition;
    }

    private Base elementBase(String typeCode, SEFRecord in) {
        switch (typeCode) {
        case "AN":
            return Base.STRING;
        case "A":
            return Base.ALPHABETIC;
        case "ID":
            return Base.IDENTIFIER;
        case "R":
            return Base.DECIMAL;
        case "DT":
            return Base.DATE;
        case "TM":
            return Base.TIME;
        case "B":
            return Base.BINARY;
        case "N":
            // EDIFACT numeric values may include a decimal mark
            return "UN".equals(agency) ? Base.DECIMAL : Base.NUMERIC;
        default:
            if (typeCode.matches("N\\d")) {
                return Base.NUMERIC;
            }
            throw in.error("Unknown element type [" + typeCode + ']');
        }
    }

    private SEFCodes getCodes(String elementId) {
        return codes.computeIfAbsent(elementId,
                                     id -> new SEFCodes(sections.get(CODES).get(id), transactionSet));
    }

    // Common

    private SEFRecord requireDefinition(String section, String id, SEFRecord referrer) {
        SEFRecord definition = sections.get(section).get(id);

        if (definition == null) {
            throw referrer.error("Reference to [" + id + "], which is not defined in " + section);
        }

        return definition;
    }

    private static EDIReference reference(EDIType type, int minOccurs, int maxOccurs) {
        Reference reference = new Reference(type.getId(), type.getType(), minOccurs, maxOccurs, null, null);
        reference.setReferencedType(type);
        return reference;
    }

    private static char readUserRequirement(SEFRecord in) {
        return in.hasNext() && USER_REQUIREMENTS.indexOf(in.peek()) > -1 ? in.next() : ' ';
    }

    private static int readRequirement(SEFRecord in) {
        if (in.accept(',')) {
            String requirement = in.readUntil(",]");

            if (requirement.length() > 1 || !REQUIREMENTS.contains(requirement)) {
                throw in.error("Unknown requirement designator [" + requirement + ']');
            }

            return "M".equals(requirement) ? 1 : 0;
        }

        return 0;
    }
}
