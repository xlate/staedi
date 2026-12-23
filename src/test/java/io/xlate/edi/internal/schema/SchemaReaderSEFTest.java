package io.xlate.edi.internal.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.xlate.edi.schema.EDIComplexType;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.schema.EDISimpleType.Base;
import io.xlate.edi.schema.EDISyntaxRule;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamReader;

class SchemaReaderSEFTest {

    static final String X12_HEADER = ".VER 1.61\n.INI\nTEST,,004 010,X,X12-4010,Test\n";
    static final String EDIFACT_HEADER = ".INI\nTEST,,D 96A,UN,D96A,Test\n.STD ,LS\n";
    static final String DICTIONARY = "\n.SEGS\nAAA=[1,M]\nBBB=[1][1]\n.ELMS\n1=AN,1,5\n";

    @Test
    void testTransactionStructure() throws Exception {
        EDIComplexType transaction = read850().getStandard();

        assertEquals(Arrays.asList("BEG:1:1", "CUR:0:1", "REF:0:" + Integer.MAX_VALUE, "DTM:0:10",
                                   "N1_LOOP:0:200", "PO1_LOOP:1:100000", "CTT_LOOP:0:1"),
                     describe(transaction));
        assertEquals(Arrays.asList("N1:1:1", "N2:0:2", "N3:0:2", "N4:0:1"), describe(child(transaction, 4)));
        assertEquals(Arrays.asList("PO1:1:1", "PID_LOOP:0:1000", "REF:0:" + Integer.MAX_VALUE),
                     describe(child(transaction, 5)));
    }

    @Test
    void testSegmentAndElementTypes() throws Exception {
        Schema schema = read850();
        EDIComplexType po1 = (EDIComplexType) schema.getType("PO1");
        assertEquals(9, po1.getReferences().size());
        assertEquals(Arrays.asList("CONDITIONAL[3, 2]", "CONDITIONAL[5, 4]", "PAIRED[6, 7]", "PAIRED[8, 9]"),
                     describeRules(po1));

        EDIComplexType c040 = child((EDIComplexType) schema.getType("REF"), 3);
        assertEquals(EDIType.Type.COMPOSITE, c040.getType());
        assertEquals(6, c040.getReferences().size());

        EDISimpleType e353 = (EDISimpleType) schema.getType("E0353");
        assertEquals("353", e353.getCode());
        assertEquals(Base.IDENTIFIER, e353.getBase());
        assertEquals(9 + 13, e353.getValueSet().size());
        assertTrue(e353.getValueSet().containsAll(Arrays.asList("00", "08", "10", "19", "20", "22")));
        assertFalse(e353.getValueSet().contains("09"));
    }

    @Test
    void testUnusedAndControlTypesNotIncluded() throws Exception {
        Schema schema = read850();
        assertFalse(schema.containsSegment("ST"));
        assertFalse(schema.containsSegment("SE"));
    }

    @Test
    void testValidTransaction() throws Exception {
        assertEquals(Collections.emptyList(), validate(read850(),
                "BEG*00*SA*PO1**20270104",
                "REF*AB**DESCRIPTION",
                "N1*BT*BUYER",
                "N1*ST*RECEIVER*92*0001",
                "N3*1 MAIN STREET",
                "PO1*1*10*EA*1.25**UP*012345678905",
                "PID*F****FIRST ITEM",
                "PID*F****AGAIN",
                "PO1*2*3*CA*20",
                "CTT*2"));
    }

    @Test
    void testInvalidTransaction() throws Exception {
        assertEquals(Arrays.asList("INVALID_CODE_VALUE@BEG1",
                                   "REQUIRED_DATA_ELEMENT_MISSING@BEG5",
                                   "SEGMENT_NOT_IN_DEFINED_TRANSACTION_SET@ZZZ",
                                   "CONDITIONAL_REQUIRED_DATA_ELEMENT_MISSING@N14",
                                   "CONDITIONAL_REQUIRED_DATA_ELEMENT_MISSING@PO12",
                                   "INVALID_CHARACTER_DATA@CTT1"),
                     validate(read850(),
                              "BEG*09*SA*PO1",
                              "ZZZ*1",
                              "N1*BT*BUYER*92",
                              "PO1*1**EA",
                              "CTT*A"));
    }

    @Test
    void testMissingMandatoryLoop() throws Exception {
        assertEquals(Arrays.asList("MANDATORY_SEGMENT_MISSING@PO1"),
                     validate(read850(), "BEG*00*SA*PO1**20270104", "CTT*0").stream()
                             .map(e -> e.replaceAll("@.*", "@PO1"))
                             .collect(Collectors.toList()));
    }

    @Test
    void testTransactionSetSelection() throws Exception {
        String sef = X12_HEADER + ".SETS\n100=[AAA]\n200=[AAA]\n200=[BBB,M,2]" + DICTIONARY;
        assertTrue(assertThrows(EDISchemaException.class, () -> read(sef)).getMessage().contains("[100, 200]"));

        SchemaFactory factory = SchemaFactory.newFactory();
        factory.setProperty(SchemaReaderSEF.TRANSACTION_SET_PROPERTY, "200");
        // The last definition takes precedence
        assertEquals(Arrays.asList("BBB:1:2"), describe(factory.createSchema(stream(sef)).getStandard()));

        factory.setProperty(SchemaReaderSEF.TRANSACTION_SET_PROPERTY, "300");
        assertThrows(EDISchemaException.class, () -> factory.createSchema(stream(sef)));
    }

    @Test
    void testLoopIdentifiersAreUnique() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=^{:1[AAA]}{:>1-10[AAA@9,M]{0100:2[BBB]}}{BBB:1[BBB]}" + DICTIONARY);
        assertEquals(Arrays.asList("AAA_LOOP:0:1", "AAA_LOOP_2:1:" + Integer.MAX_VALUE, "BBB_LOOP:0:1"),
                     describe(schema.getStandard()));
        assertNotNull(schema.getType("0100"));
        assertTrue(schema.containsSegment("AAA"));
    }

    @Test
    void testGuidelineSyntaxAccepted() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=[.AAA*1@3,,2][!BBB*2,M]"
                + "\n.SEGS\nAAA=[&C1*1,M][-2@7;2:4,X,3]+P0102,.M[:3:2].,..\nBBB=[$2],#,@"
                + "\n.COMS\nC1=[1,M][1],.@"
                + "\n.ELMS\n1=N2,1,5\n2=ID,1,0"
                + "\n.CODES\n2=A,B%[(1)A{C}]+100/3///2");
        assertEquals(Arrays.asList("AAA:0:2", "BBB:1:1"), describe(schema.getStandard()));
        assertEquals(Arrays.asList("C1:1:1", "E0002:0:3"), describe(child(schema.getStandard(), 0)));
        assertEquals(2, ((EDISimpleType) schema.getType("E0001")).getScale());
        assertEquals(Integer.MAX_VALUE, ((EDISimpleType) schema.getType("E0002")).getMaxLength());
        assertEquals(2, ((EDISimpleType) schema.getType("E0002")).getValueSet().size());
    }

    @Test
    void testEdifactMessage() throws Exception {
        Schema schema = read(EDIFACT_HEADER
                + ".SETS\nORDERS=^[UNH,M][BGM,M]+1@213{:10[RFF,M][DTM@3,C,5]}^[UNS,M][UNT,M]"
                + "\n.SEGS\nBGM=[C002][1004]+D5(020,010)D1(010,020)\nRFF=[C506,M]\nDTM=[C507,M]\nUNS=[0081,M]"
                + "\n.COMS\nC002=[1001][1000]+D7(010,020)\nC506=[1153,M][1154]\nC507=[2005,M][2380]"
                + "\n.ELMS\n0081=A,1,1\n1000=AN,1,35\n1001=AN,1,3\n1004=AN,1,35\n1153=AN,1,3\n1154=AN,1,35\n2005=AN,1,3\n2380=N,1,35");
        assertEquals(Arrays.asList("BGM:1:1", "RFF_LOOP:1:10", "UNS:1:1"), describe(schema.getStandard()));
        assertEquals(Arrays.asList("CONDITIONAL[2, 1]", "SINGLE[1, 2]"),
                     describeRules((EDIComplexType) schema.getType("BGM")));
        assertEquals(Arrays.asList("FIRSTONLY[1, 2]"), describeRules((EDIComplexType) schema.getType("C002")));
        assertEquals(Base.DECIMAL, ((EDISimpleType) schema.getType("E2380")).getBase());
    }

    @Test
    void testCodeRangesAndPartitions() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\nAAA=[1][2]\n.ELMS\n1=ID,2,2\n2=AN,3,5"
                + "\n.CODES\n1=A8:B1,Z9\n2=BAG,BOX|01:02");
        assertEquals(Arrays.asList("A8", "A9", "B0", "B1", "Z9"),
                     new ArrayList<>(((EDISimpleType) schema.getType("E0001")).getValueSet()));
        assertEquals(Arrays.asList("BAG", "BOX", "BAG01", "BAG02", "BOX01", "BOX02"),
                     new ArrayList<>(((EDISimpleType) schema.getType("E0002")).getValueSet()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "100=[ZZZ]     | Reference to [ZZZ]",
            "100=[AAA,Q]   | Unknown requirement designator [Q]",
            "100=[AAA,M,x] | Expected a number",
            "100=[AAA      | Unexpected end of record",
            "100={:1[AAA]  | Loop is not closed",
            "100=[AAA]}    | Unexpected character '}'",
            "100={:1}      | Loop does not contain any segments",
            "100={:1{:1[AAA]}} | Loop must begin with a segment",
            "100           | Expected '='" })
    void testInvalidTransactionSets(String definition, String message) {
        EDISchemaException thrown = assertThrows(EDISchemaException.class,
                                                 () -> read(X12_HEADER + ".SETS\n" + definition + DICTIONARY));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
        assertEquals(5, thrown.getLocation().getLineNumber());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "AAA=[1]+P0102   | 1=AN,1,5 | A   | Syntax rule position 2 does not exist",
            "AAA=[1][1]+Z0102 | 1=AN,1,5 | A  | Unknown syntax rule [Z]",
            "AAA=[1][1]+D8(010,020) | 1=AN,1,5 | A | Unknown dependency note [D8]",
            "AAA=[1]         | 2=AN,1,5 | A   | Reference to [1]",
            "AAA=[1]         | 1=QQ,1,5 | A   | Unknown element type [QQ]",
            "AAA=[1]         | 1=ID,1,5 | A:10 | Invalid code range [A:10]",
            "AAA=[1]         | 1=ID,1,5 | 9:1 | Invalid code range [9:1]",
            "AAA=[1]         | 1=ID,1,9 | 000000:999999 | Invalid code range" })
    void testInvalidDictionaries(String segment, String element, String codes, String message) {
        EDISchemaException thrown = assertThrows(EDISchemaException.class,
                                                 () -> read(X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\n" + segment
                                                         + "\n.ELMS\n" + element + "\n.CODES\n1=" + codes));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            ".SETS                              | must begin with .VER or .INI",
            ".VER 1.6                           | does not contain an .INI record",
            ".INI;TEST,,1,TD,TRADACOMS,Test     | Unsupported SEF responsible agency code [TD]",
            ".INI;TEST,,1,X,X12,Test;.STD ,RE,FX | Fixed-length standards" })
    void testInvalidHeaders(String sef, String message) {
        EDISchemaException thrown = assertThrows(EDISchemaException.class, () -> read(sef.replace(';', '\n')));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
    }

    static Schema read850() throws EDISchemaException {
        return SchemaFactory.newFactory()
                .createSchema(SchemaReaderSEFTest.class.getResource("/sef/850-minimal.sef"));
    }

    static Schema read(String sef) throws EDISchemaException {
        return SchemaFactory.newFactory().createSchema(stream(sef));
    }

    static ByteArrayInputStream stream(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.ISO_8859_1));
    }

    static EDIComplexType child(EDIComplexType parent, int index) {
        return (EDIComplexType) parent.getReferences().get(index).getReferencedType();
    }

    static List<String> describe(EDIComplexType type) {
        List<String> references = new ArrayList<>();
        for (EDIReference ref : type.getReferences()) {
            references.add(ref.getReferencedType().getId() + ":" + ref.getMinOccurs() + ":" + ref.getMaxOccurs());
        }
        return references;
    }

    static List<String> describeRules(EDIComplexType type) {
        List<String> rules = new ArrayList<>();
        for (EDISyntaxRule rule : type.getSyntaxRules()) {
            rules.add(rule.getType() + rule.getPositions().toString());
        }
        return rules;
    }

    static List<String> validate(Schema schema, String... segments) throws Exception {
        String data = "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *270104*0100*U*00401*000000001*0*T*:~"
                + "GS*PO*SENDER*RECEIVER*20270104*0100*1*X*004010~"
                + "ST*850*0001~"
                + String.join("~", segments)
                + "~SE*" + (segments.length + 2) + "*0001~GE*1*1~IEA*1*000000001~";
        List<String> errors = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream(data))) {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    reader.setTransactionSchema(schema);
                } else if (event.isError()) {
                    errors.add(reader.getErrorType() + "@" + reader.getLocation().getSegmentTag()
                            + (event == EDIStreamEvent.SEGMENT_ERROR ? "" : reader.getLocation().getElementPosition()));
                }
            }
        }

        return errors;
    }
}
