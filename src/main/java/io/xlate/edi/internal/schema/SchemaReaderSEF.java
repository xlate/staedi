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

import javax.xml.stream.Location;

import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.EDISimpleType.Base;
import io.xlate.edi.schema.EDISyntaxRule;
import io.xlate.edi.schema.EDIType;

/**
 * Reads the standard structure of a single transaction set or message from a
 * Standard Exchange Format (SEF) file, as described by version 1.61 of the
 * specification.
 *
 * Only the originating standard is read. The restrictions of an implementation
 * guideline (user requirements, masks, changed lengths, code sets, value lists,
 * and semantic rules) are not enforced, and a warning is logged when a file
 * contains them.
 */
class SchemaReaderSEF implements SchemaReader {

    private static final Logger LOGGER = Logger.getLogger(SchemaReaderSEF.class.getName());

    /**
     * Provisional name of the property selecting the transaction set or message
     * to be read, required when a file defines more than one.
     */
    static final String TRANSACTION_SET_PROPERTY = "io.xlate.edi.schema.SEF_TRANSACTION_SET";

    static final int UNLIMITED = Integer.MAX_VALUE;
    static final int MAX_CODES = 100_000;

    private static final String SETS = ".SETS";
    private static final String SEGS = ".SEGS";
    private static final String COMS = ".COMS";
    private static final String ELMS = ".ELMS";
    private static final String CODES = ".CODES";
    private static final Set<String> DEFINITION_SECTIONS = new HashSet<>(Arrays.asList(SETS, SEGS, COMS, ELMS, CODES));
    private static final Set<String> RULE_SECTIONS = new HashSet<>(Arrays.asList(".VALREFS", ".SEMREFS"));

    private static final Set<String> HEADER_SEGMENTS = new HashSet<>(Arrays.asList("ST", "UNH"));
    private static final Set<String> TRAILER_SEGMENTS = new HashSet<>(Arrays.asList("SE", "UNT"));

    private static final String USER_REQUIREMENTS = ".!$-&";
    private static final String REQUIREMENTS = "MOFCX";

    private final InputStream stream;
    private final Map<String, Object> properties;

    private final Map<String, Map<String, RecordCursor>> sections = new HashMap<>();
    private final Map<String, EDIType> types = new HashMap<>(100);
    private final Set<String> ignored = new TreeSet<>();
    private String agency = "";

    SchemaReaderSEF(InputStream stream, Map<String, Object> properties) {
        this.stream = stream;
        this.properties = properties;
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
        readTransaction(selectTransaction());

        if (!ignored.isEmpty()) {
            LOGGER.warning(() -> "SEF implementation guideline content is not enforced: " + String.join(", ", ignored));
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
                    throw error("SEF file must begin with .VER or .INI", number, 1);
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
            throw error("SEF file does not contain an .INI record", number, 1);
        }
    }

    private void readStandardOptions(String line, int number) {
        if (Arrays.asList(line.substring(".STD".length()).trim().split(",")).contains("FX")) {
            throw error("Fixed-length standards (.STD ,FX) are not supported", number, 1);
        }
    }

    private void readInitialization(String line, int number) {
        String[] fields = line.split(",", 6);
        agency = fields.length > 3 ? fields[3] : "";

        // X12, its TDCC predecessor, and EDIFACT
        if (!Arrays.asList("X", "T", "UN").contains(agency)) {
            throw error("Unsupported SEF responsible agency code [" + agency + ']', number, 1);
        }
    }

    private void readDefinition(String section, String line, int number) {
        int delimiter = line.indexOf('=');

        if (delimiter < 1) {
            throw error("Expected '=' in " + section + " record", number, 1);
        }

        // The last of any duplicate definitions takes precedence
        sections.get(section).put(line.substring(0, delimiter), new RecordCursor(line, number, delimiter + 1));
    }

    private RecordCursor selectTransaction() {
        final Map<String, RecordCursor> sets = sections.get(SETS);
        final Object selected = properties.get(TRANSACTION_SET_PROPERTY);

        if (selected != null) {
            RecordCursor definition = sets.get(selected.toString());

            if (definition == null) {
                throw StaEDISchemaFactory.schemaException("SEF file does not define transaction set [" + selected
                        + "], available: " + sets.keySet());
            }

            return definition;
        }

        if (sets.size() != 1) {
            throw StaEDISchemaFactory.schemaException("SEF file must define exactly one transaction set unless property "
                    + TRANSACTION_SET_PROPERTY + " is set, available: " + sets.keySet());
        }

        return sets.values().iterator().next();
    }

    // Transaction sets, loops, and segments

    private static class LoopBuilder {
        String id;
        int maxOccurs = 1;
        int minOccurs = 0;
        final List<EDIReference> references = new ArrayList<>();
    }

    private void readTransaction(RecordCursor in) {
        final Deque<LoopBuilder> open = new ArrayDeque<>();
        open.push(new LoopBuilder());

        while (in.hasNext()) {
            switch (in.peek()) {
            case '^':
                in.next();
                break;
            case '+':
            case '-':
                // Position number increments have no function in the structure
                in.next();
                in.readNumber();
                break;
            case '@':
                in.next();
                in.readNumber();
                break;
            case '{':
                if (open.size() > 1 && open.peek().references.isEmpty()) {
                    throw in.error("Loop must begin with a segment");
                }
                open.push(readLoopStart(in));
                break;
            case '}':
                readLoopEnd(in, open);
                break;
            case '[':
                readSegmentReference(in, open);
                break;
            default:
                throw in.unexpected();
            }
        }

        if (open.size() > 1) {
            throw in.error("Loop is not closed");
        }

        types.put(StaEDISchema.TRANSACTION_ID,
                  new StructureType(StaEDISchema.TRANSACTION_ID,
                                    EDIType.Type.TRANSACTION,
                                    StaEDISchema.TRANSACTION_ID,
                                    open.pop().references,
                                    Collections.emptyList(),
                                    null,
                                    null));
    }

    private LoopBuilder readLoopStart(RecordCursor in) {
        LoopBuilder loop = new LoopBuilder();
        in.require('{');
        loop.id = in.readUntil(":[+-@{}");

        if (in.accept(':')) {
            loop.maxOccurs = in.readMaximum();
        }

        return loop;
    }

    private void readLoopEnd(RecordCursor in, Deque<LoopBuilder> open) {
        if (open.size() == 1) {
            throw in.unexpected();
        }

        LoopBuilder loop = open.pop();

        if (loop.references.isEmpty()) {
            throw in.error("Loop does not contain any segments");
        }

        in.require('}');
        LoopType type = new LoopType(uniqueLoopId(loop), loop.references, Collections.emptyList(), null, null, null, null);
        types.put(type.getId(), type);
        open.peek().references.add(reference(type, loop.minOccurs, loop.maxOccurs));
    }

    /**
     * Loops usually have no identifier of their own in SEF, and all types share
     * a single name space, so the identifier is derived from the first segment.
     */
    private String uniqueLoopId(LoopBuilder loop) {
        String base = loop.id;

        if (base.isEmpty()) {
            base = loop.references.get(0).getReferencedType().getId() + "_LOOP";
        } else if (sections.get(SEGS).containsKey(base) || sections.get(COMS).containsKey(base)) {
            base = base + "_LOOP";
        }

        String id = base;

        for (int i = 2; types.containsKey(id); i++) {
            id = base + '_' + i;
        }

        return id;
    }

    private void readSegmentReference(RecordCursor in, Deque<LoopBuilder> open) {
        in.require('[');
        readUserRequirement(in, "segment user requirements");
        String tag = in.readName("*@,]");

        if (in.accept('*')) {
            in.readNumber();
            ignored.add("segment masks");
        }

        if (in.accept('@')) {
            in.readNumber();
        }

        int minOccurs = readRequirement(in);
        int maxOccurs = in.accept(',') ? in.readMaximum() : 1;
        in.require(']');

        LoopBuilder parent = open.peek();

        if (open.size() == 1 && (HEADER_SEGMENTS.contains(tag) || TRAILER_SEGMENTS.contains(tag))) {
            // Defined by the control schema
            return;
        }

        if (open.size() > 1 && parent.references.isEmpty()) {
            // The requirement of the first segment is that of the loop, the segment itself is always mandatory
            parent.minOccurs = minOccurs;
            minOccurs = 1;
            maxOccurs = 1;
        }

        parent.references.add(reference(getSegment(tag, in), minOccurs, maxOccurs));
    }

    private EDIType getSegment(String tag, RecordCursor referrer) {
        return types.containsKey(tag) ? types.get(tag) : readStructure(SEGS, tag, EDIType.Type.SEGMENT, referrer);
    }

    // Segment and composite dictionaries

    private EDIType readStructure(String section, String id, EDIType.Type type, RecordCursor referrer) {
        RecordCursor in = requireDefinition(section, id, referrer);
        List<EDIReference> references = new ArrayList<>();
        readElementReferences(in, type, references);
        List<EDISyntaxRule> rules = new ArrayList<>(2);

        if (in.accept('+')) {
            while (in.hasNext() && in.peek() != ',') {
                rules.add(readSyntaxRule(in, references.size()));
            }
        }

        if (in.hasNext()) {
            in.require(',');
            // The rest of the record is made of masks, reported when used by a transaction set
        }

        StructureType structure = new StructureType(id, type, id, references, rules, null, null);
        types.put(id, structure);
        return structure;
    }

    private void readElementReferences(RecordCursor in, EDIType.Type parent, List<EDIReference> references) {
        while (in.hasNext()) {
            if (in.peek() == '[') {
                references.add(readElementReference(in, parent));
            } else if (in.accept('{')) {
                int count = in.readNumber();
                List<EDIReference> pattern = new ArrayList<>();
                readElementReferences(in, parent, pattern);
                in.require('}');

                if ((long) count * pattern.size() + references.size() > 999) {
                    throw in.error("Too many elements in repeating pattern");
                }

                for (int i = 0; i < count; i++) {
                    references.addAll(pattern);
                }
            } else {
                return;
            }
        }
    }

    private EDIReference readElementReference(RecordCursor in, EDIType.Type parent) {
        in.require('[');
        readUserRequirement(in, "element user requirements");
        String id = in.readName("*@;,]");

        if (in.accept('*')) {
            in.readNumber();
            ignored.add("composite masks");
        }

        if (in.accept('@')) {
            in.readNumber();
        }

        if (in.accept(';')) {
            in.readUntil(",]");
            ignored.add("changed element lengths");
        }

        int minOccurs = readRequirement(in);
        int maxOccurs = in.accept(',') ? in.readMaximum() : 1;
        in.require(']');

        if (parent == EDIType.Type.SEGMENT && sections.get(COMS).containsKey(id)) {
            EDIType composite = types.get(id);

            if (composite == null) {
                composite = readStructure(COMS, id, EDIType.Type.COMPOSITE, in);
            }

            return reference(composite, minOccurs, maxOccurs);
        }

        return reference(getElement(id, in), minOccurs, maxOccurs);
    }

    private EDISyntaxRule readSyntaxRule(RecordCursor in, int elementCount) {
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

    private static EDISyntaxRule.Type readDependencyType(RecordCursor in) {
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

    private EDIType getElement(String id, RecordCursor referrer) {
        // Prefixed and padded because identifiers such as '1' would otherwise be the same as segment 'E1'
        final String typeId = "E" + ("0000" + id).substring(Math.min(id.length(), 4));

        if (types.containsKey(typeId)) {
            return types.get(typeId);
        }

        RecordCursor in = requireDefinition(ELMS, id, referrer);
        String typeCode = in.readName(",");
        in.require(',');
        int minLength = in.readNumber();
        in.require(',');
        int maxLength = in.readNumber();

        if (maxLength == 0) {
            maxLength = UNLIMITED;
        }

        Base base = elementBase(typeCode, in);
        int scale = -1;

        if (base == Base.NUMERIC) {
            scale = typeCode.length() > 1 ? typeCode.charAt(1) - '0' : 0;
        }

        ElementType element = new ElementType(typeId,
                                              base,
                                              scale,
                                              id,
                                              id.matches("\\d{1,9}") ? Integer.parseInt(id) : -1,
                                              minLength,
                                              maxLength,
                                              readCodes(id),
                                              Collections.emptyList(),
                                              null,
                                              null);
        types.put(typeId, element);
        return element;
    }

    private Base elementBase(String typeCode, RecordCursor in) {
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

    private Map<String, String> readCodes(String elementId) {
        RecordCursor in = sections.get(CODES).get(elementId);

        if (in == null) {
            return Collections.emptyMap();
        }

        String dictionary = in.readUntil("%");

        if (in.hasNext()) {
            ignored.add("code sets");
        }

        List<String> codes = Collections.singletonList("");
        Map<String, String> values = new LinkedHashMap<>();

        // Each partition holds the codes for the next part of the value; later parts may be omitted
        for (String partition : dictionary.split("\\|")) {
            List<String> part = expandCodes(partition, in);

            if ((long) codes.size() * part.size() > MAX_CODES) {
                throw in.error("Too many code values");
            }

            List<String> combined = new ArrayList<>(codes.size() * part.size());

            for (String prefix : codes) {
                for (String code : part) {
                    combined.add(prefix + code);
                }
            }

            combined.forEach(code -> values.put(code, null));
            codes = combined;
        }

        return values;
    }

    private static List<String> expandCodes(String list, RecordCursor in) {
        List<String> codes = new ArrayList<>();

        for (String entry : list.split(",")) {
            int separator = entry.indexOf(':');

            if (separator < 0) {
                if (!entry.isEmpty()) {
                    codes.add(entry);
                }
                continue;
            }

            final String last = entry.substring(separator + 1);
            String code = entry.substring(0, separator);

            if (code.isEmpty() || code.length() != last.length()) {
                throw in.error("Invalid code range [" + entry + ']');
            }

            codes.add(code);

            while (!code.equals(last)) {
                code = nextCode(code);

                if (code == null || codes.size() >= MAX_CODES) {
                    throw in.error("Invalid code range [" + entry + ']');
                }

                codes.add(code);
            }
        }

        return codes;
    }

    /**
     * Increment a code of digits and upper case letters, e.g. A9 is followed by
     * B0, or return null when there is no following code of the same length.
     */
    private static String nextCode(String code) {
        char[] next = code.toCharArray();

        for (int i = next.length - 1; i >= 0; i--) {
            if (next[i] == '9') {
                next[i] = '0';
            } else if (next[i] == 'Z') {
                next[i] = 'A';
            } else {
                next[i]++;
                return new String(next);
            }
        }

        return null;
    }

    // Common

    private RecordCursor requireDefinition(String section, String id, RecordCursor referrer) {
        RecordCursor definition = sections.get(section).get(id);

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

    private void readUserRequirement(RecordCursor in, String description) {
        if (in.hasNext() && USER_REQUIREMENTS.indexOf(in.peek()) > -1) {
            in.next();
            ignored.add(description);
        }
    }

    private static int readRequirement(RecordCursor in) {
        if (in.accept(',')) {
            String requirement = in.readUntil(",]");

            if (requirement.length() > 1 || !REQUIREMENTS.contains(requirement)) {
                throw in.error("Unknown requirement designator [" + requirement + ']');
            }

            return "M".equals(requirement) ? 1 : 0;
        }

        return 0;
    }

    static StaEDISchemaReadException error(String message, int line, int column) {
        return new StaEDISchemaReadException(message + " at line " + line + ", column " + column,
                                             new RecordLocation(line, column),
                                             null);
    }

    /**
     * Position within the text of a single record.
     */
    private static class RecordCursor {
        private final String text;
        private final int line;
        private int position;

        RecordCursor(String text, int line, int position) {
            this.text = text;
            this.line = line;
            this.position = position;
        }

        boolean hasNext() {
            return position < text.length();
        }

        char peek() {
            if (!hasNext()) {
                throw error("Unexpected end of record");
            }
            return text.charAt(position);
        }

        char next() {
            char value = peek();
            position++;
            return value;
        }

        boolean accept(char expected) {
            if (hasNext() && text.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        void require(char expected) {
            if (peek() != expected) {
                throw error("Expected '" + expected + "' but found '" + peek() + '\'');
            }
            position++;
        }

        String readUntil(String delimiters) {
            int start = position;
            while (hasNext() && delimiters.indexOf(text.charAt(position)) < 0) {
                position++;
            }
            return text.substring(start, position);
        }

        String readName(String delimiters) {
            String name = readUntil(delimiters);
            if (name.isEmpty()) {
                throw error("Expected an identifier");
            }
            return name;
        }

        String readDigits() {
            int start = position;
            while (hasNext() && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
                position++;
            }
            if (start == position) {
                throw error("Expected a number");
            }
            return text.substring(start, position);
        }

        int readNumber() {
            String digits = readDigits();
            try {
                return Integer.parseInt(digits);
            } catch (@SuppressWarnings("unused") NumberFormatException e) {
                throw error("Number is too large [" + digits + ']');
            }
        }

        int readMaximum() {
            if (accept('>')) {
                require('1');
                return UNLIMITED;
            }
            return readNumber();
        }

        StaEDISchemaReadException unexpected() {
            return error("Unexpected character '" + peek() + '\'');
        }

        StaEDISchemaReadException error(String message) {
            return SchemaReaderSEF.error(message, line, position + 1);
        }
    }

    private static class RecordLocation implements Location {
        private final int line;
        private final int column;

        RecordLocation(int line, int column) {
            this.line = line;
            this.column = column;
        }

        @Override
        public int getLineNumber() {
            return line;
        }

        @Override
        public int getColumnNumber() {
            return column;
        }

        @Override
        public int getCharacterOffset() {
            return -1;
        }

        @Override
        public String getPublicId() {
            return null;
        }

        @Override
        public String getSystemId() {
            return null;
        }
    }
}
