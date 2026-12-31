package io.xlate.edi.internal.schema.sef;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.EDIComplexType;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.schema.EDISimpleType.Base;
import io.xlate.edi.schema.EDISyntaxRule;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.schema.implementation.Discriminator;
import io.xlate.edi.schema.implementation.EDITypeImplementation;
import io.xlate.edi.schema.implementation.ElementImplementation;
import io.xlate.edi.schema.implementation.LoopImplementation;
import io.xlate.edi.schema.implementation.SegmentImplementation;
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
        // The last definition takes precedence
        assertEquals(Arrays.asList("BBB:1:2"), describe(factory.createSchema(stream(sef), "200").getStandard()));

        EDISchemaException thrown = assertThrows(EDISchemaException.class, () -> factory.createSchema(stream(sef), "300"));
        assertTrue(thrown.getMessage().contains("does not define transaction type [300], available: [100, 200]"));
    }

    @Test
    void testTransactionTypeWithLocation() throws Exception {
        SchemaFactory factory = SchemaFactory.newFactory();
        URL location = getClass().getResource("/sef/850-minimal.sef");
        assertEquals(factory.createSchema(location), factory.createSchema(location, "850"));
        assertThrows(EDISchemaException.class, () -> factory.createSchema(location, "810"));
    }

    @Test
    void testTransactionTypeIgnoredForXML() throws Exception {
        SchemaFactory factory = SchemaFactory.newFactory();
        URL location = getClass().getResource("/x12/EDISchema997.xml");
        assertEquals(factory.createSchema(location), factory.createSchema(location, "850"));
    }

    @Test
    void testLoopIdentifiersAreUnique() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=^{:1[AAA]{0100:2[BBB]}}{BBB:1[BBB]}[BBB@9]{:>1[AAA,M]}" + DICTIONARY);
        assertEquals(Arrays.asList("AAA_LOOP:0:1", "BBB_LOOP:0:1", "BBB:0:1", "AAA_LOOP_2:1:" + Integer.MAX_VALUE),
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
        // Includes the code added by the guideline
        assertEquals(new HashSet<>(Arrays.asList("A", "B", "C")), ((EDISimpleType) schema.getType("E0002")).getValueSet());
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
            "100=[AAA*3]   | Reference to mask 3, which is not defined for [AAA]",
            "100=[,M]      | Expected an identifier",
            "100=[AAA,M,99999999999] | Number is too large [99999999999]",
            "100=[AAA,M,>2] | Expected '1' but found '2'",
            "100=AAA       | Unexpected character 'A'",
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
            "AAA=[1][1]+P010 | 1=AN,1,5 | A   | Invalid syntax rule positions [010]",
            "AAA=[1][1]+D1(010,025) | 1=AN,1,5 | A | Invalid dependency note position [25]",
            "AAA=[1]+P0001   | 1=AN,1,5 | A   | Syntax rule position 0 does not exist",
            "AAA={1000[1]}   | 1=AN,1,5 | A   | Too many elements in repeating pattern",
            "AAA=[1],..      | 1=AN,1,5 | A   | Mask has too many entries",
            "AAA=[1],M       | 1=AN,1,5 | A   | Unexpected character 'M'",
            "AAA=[1],.Q      | 1=AN,1,5 | A   | Unexpected character 'Q'",
            "AAA=[1]         | 2=AN,1,5 | A   | Reference to [1]",
            "AAA=[1],.[x]    | 1=AN,1,5 | A   | Invalid length or repeat count [x]",
            "AAA=[1;1:x]     | 1=AN,1,5 | A   | Invalid length or repeat count [x]",
            "AAA=[1]         | 1=QQ,1,5 | A   | Unknown element type [QQ]",
            "AAA=[1]         | 1=ID,1,5 | A:10 | Invalid code range [A:10]",
            "AAA=[1]         | 1=ID,1,5 | 9:1 | Invalid code range [9:1]",
            "AAA=[1]         | 1=ID,1,5 | A%[#1]+100/1///1 | Invalid reference to code set [#1]",
            "AAA=[1]         | 1=ID,1,5 | A%[{B]+100/1///1 | Expected '}' in code set",
            "AAA=[1]         | 1=ID,1,9 | 0000:9999¦0000:9999 | Too many code values",
            "AAA=[1]         | 1=ID,1,9 | 000000:999999 | Invalid code range" })
    void testInvalidDictionaries(String segment, String element, String codes, String message) {
        EDISchemaException thrown = assertThrows(EDISchemaException.class,
                                                 () -> read(X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\n" + segment
                                                         + "\n.ELMS\n" + element + "\n.CODES\n1=" + codes.replace('¦', '|')));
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

    @Test
    void testSyntaxRuleTypes() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=[AAA][BBB]\n.SEGS\nAAA=[1][1][1]+E0102L010203"
                + "\nBBB=[1][1]+D1(010,020)D2(010,020)D3(010,020)D4(010,020)D5(010,020)D6(010,020)D7(010,020)"
                + "\n.ELMS\n1=AN,1,5");
        assertEquals(Arrays.asList("EXCLUSION[1, 2]", "LIST[1, 2, 3]"),
                     describeRules((EDIComplexType) schema.getType("AAA")));
        assertEquals(Arrays.asList("SINGLE[1, 2]", "PAIRED[1, 2]", "REQUIRED[1, 2]", "EXCLUSION[1, 2]",
                                   "CONDITIONAL[1, 2]", "LIST[1, 2]", "FIRSTONLY[1, 2]"),
                     describeRules((EDIComplexType) schema.getType("BBB")));
    }

    @ParameterizedTest
    @CsvSource({
            "X,  N,  NUMERIC, 0",
            "X,  N2, NUMERIC, 2",
            "UN, N,  DECIMAL,",
            "X,  B,  BINARY,",
            "X,  A,  ALPHABETIC," })
    void testElementTypes(String agency, String typeCode, Base base, Integer scale) throws Exception {
        Schema schema = read(".INI\nTEST,,1," + agency + ",TEST,Test\n.SETS\n100=[AAA]\n.SEGS\nAAA=[1]\n.ELMS\n1="
                + typeCode + ",1,5");
        EDISimpleType element = (EDISimpleType) schema.getType("E0001");
        assertEquals(base, element.getBase());
        assertEquals(scale, element.getScale());
    }

    @Test
    void testBlankLinesAndRulesIgnored() throws Exception {
        Schema schema = read(X12_HEADER + "\n.SETS\n\n100=[AAA,M]" + DICTIONARY + "\n.SEMREFS\nRULE=ignored\n\n");
        assertEquals(Arrays.asList("AAA:1:1"), describe(schema.getStandard()));
        assertNull(schema.getImplementation());
    }

    @Test
    void testLoopIdentifierSameAsSegment() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100={AAA:1[AAA,M]}" + DICTIONARY);
        assertEquals(Arrays.asList("AAA_LOOP:1:1"), describe(schema.getStandard()));
    }

    @ParameterizedTest
    @CsvSource({ "0, Exception checking schema format", "60, Unable to read SEF stream" })
    void testStreamFailure(int length, String message) {
        byte[] content = Arrays.copyOf((X12_HEADER + ".SETS\n100=[AAA]" + DICTIONARY).getBytes(StandardCharsets.ISO_8859_1), length);
        IOException failure = new IOException("test failure");
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }
        };
        InputStream stream = new SequenceInputStream(new ByteArrayInputStream(content), failing);
        SchemaFactory factory = SchemaFactory.newFactory();
        EDISchemaException thrown = assertThrows(EDISchemaException.class, () -> factory.createSchema(stream));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
        assertEquals(failure, thrown.getCause());
    }

    // Implementation guidelines

    @Test
    void testStandardWithoutGuidelineHasNoImplementation() throws Exception {
        assertNull(read850().getImplementation());
    }

    @Test
    void testAlternateLoopsMergedInStandard() throws Exception {
        EDIComplexType transaction = readGuideline().getStandard();
        assertEquals(Arrays.asList("BHT:1:1", "NM1_LOOP:1:2", "HL_LOOP:1:" + Integer.MAX_VALUE), describe(transaction));
        // PER is only present in the first of the alternates
        assertEquals(Arrays.asList("NM1:1:1", "PER:0:2"), describe(child(transaction, 1)));
        EDIComplexType billing = child(transaction, 2);
        assertEquals(Arrays.asList("HL:1:1", "NM1_LOOP_2:0:2", "SBR:0:1", "2300:0:100"), describe(billing));
        assertEquals(Arrays.asList("NM1:1:1", "N3:1:1", "N4:0:1", "REF:0:3"), describe(child(billing, 1)));
    }

    @Test
    void testAlternateLoopsInImplementation() throws Exception {
        LoopImplementation implementation = readGuideline().getImplementation();
        List<EDITypeImplementation> sequence = implementation.getSequence();
        assertEquals(Arrays.asList("BHT", "1000A", "1000B", "2000A", "2000B"),
                     sequence.stream().map(EDITypeImplementation::getCode).collect(Collectors.toList()));
        Discriminator discriminator = ((LoopImplementation) sequence.get(1)).getDiscriminator();
        assertEquals(1, discriminator.getElementPosition());
        assertEquals(Collections.singleton("41"), discriminator.getValueSet());
    }

    @Test
    void testValidGuidelineTransaction() throws Exception {
        assertEquals(Collections.emptyList(), validate(readGuideline(), VALID_CLAIM));
    }

    @Test
    void testLoopCodesReportedForAlternates() throws Exception {
        assertEquals(Arrays.asList("1000A", "1000B", "2000A", "2010AA", "2010AB", "2000B", "2300", "2300", "2000A", "2010AA"),
                     readLoops(readGuideline(), VALID_CLAIM));
    }

    @Test
    void testHierarchicalLoopsNestedWhenReading() throws Exception {
        List<String> levels = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(stream(interchange(VALID_CLAIM)))) {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    reader.setTransactionSchema(readGuideline());
                } else if ((event == EDIStreamEvent.START_LOOP || event == EDIStreamEvent.END_LOOP)
                        && reader.getReferenceCode().startsWith("2000")) {
                    levels.add((event == EDIStreamEvent.START_LOOP ? "+" : "-") + reader.getReferenceCode());
                }
            }
        }

        assertEquals(Arrays.asList("+2000A", "+2000B", "-2000B", "-2000A", "+2000A", "-2000A"), levels);
    }

    @Test
    void testUnnamedAlternateLoopCodes() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850={:1[AAA,M][BBB]}{:1-10[AAA@3,M]}"
                + "\n.SEGS\nAAA=[1,M]\nBBB=[1]\n.ELMS\n1=ID,1,2\n.CODES\n1=A,B%[A]+850/1///1[B]+850/3///1");
        assertEquals(Arrays.asList("AAA_LOOP-1", "AAA_LOOP-2"), readLoops(schema, "AAA*A", "BBB*A", "AAA*B"));
    }

    @Test
    void testEdifactMessageValidation() throws Exception {
        // Two NAD groups, for the buyer (BY) and supplier (SU)
        String sef = EDIFACT_HEADER
                + ".SETS\nORDERS=^[UNH,M][BGM,M]{:1[NAD,M]}{:1-20[NAD@6,M]}^[UNS,M][UNT,M]"
                + "\n.SEGS\nBGM=[C002][1004]\nNAD=[3035,M][C082]\nUNS=[0081,M]"
                + "\n.COMS\nC002=[1001,M][1131]\nC082=[3039,M][1131][3055]"
                + "\n.ELMS\n0081=A,1,1\n1001=AN,1,3\n1004=AN,1,35\n1131=AN,1,3\n3035=AN,1,3\n3039=AN,1,17\n3055=AN,1,3"
                + "\n.CODES\n1001=220\n3035=BY,DP,SU%[BY]+ORDERS/4///1[SU]+ORDERS/6///1";

        assertEquals(Collections.emptyList(),
                     validateMessage(sef, "BGM+220+PO1", "NAD+BY+123::9", "NAD+SU+456::9", "UNS+S"));
        assertEquals(Arrays.asList("INVALID_CODE_VALUE@BGM1", "IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@NAD",
                                   "IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES@UNT"),
                     validateMessage(sef, "BGM+999+PO1", "NAD+BY+123::9", "NAD+DP+456::9", "UNS+S"));
    }

    static List<String> validateMessage(String sef, String... segments) throws Exception {
        String data = "UNB+UNOA:3+SENDER+RECEIVER+270104:0100+1'UNH+1+ORDERS:D:96A:UN'"
                + String.join("'", segments)
                + "'UNT+" + (segments.length + 2) + "+1'UNZ+1+1'";
        List<String> errors = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream(data))) {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    Schema schema = SchemaFactory.newFactory().createSchema(stream(sef), reader.getTransactionType());
                    reader.setTransactionSchema(schema);
                } else if (event.isError()) {
                    errors.add(reader.getErrorType() + "@" + reader.getLocation().getSegmentTag()
                            + (event == EDIStreamEvent.SEGMENT_ERROR ? "" : reader.getLocation().getElementPosition()));
                }
            }
        }

        return errors;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // Receiver is missing
            "NM1*40*2*RECEIVER | '' | IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES@SE",
            // Submitter contact is mandatory, but only for the submitter
            "PER*IC*CONTACT | '' | IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE@NM1",
            // Dictionary code not used by any of the alternates
            "NM1*40*2*RECEIVER | NM1*IL*2*RECEIVER | IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@NM1;IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES@SE",
            // Element removed by a mask
            "NM1*87*2*PAY TO | NM1*87*2*PAY TO*FIRST | IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT@NM14",
            // Element made mandatory by a mask
            "NM1*85*2*BILLING | NM1*85*2 | REQUIRED_DATA_ELEMENT_MISSING@NM13",
            // Code attached to the segment dictionary
            "CLM*A1*100 | CLM*A1*100*9 | IMPLEMENTATION_INVALID_CODE_VALUE@CLM3",
            // Segment not used
            "N3*PO BOX 1 | N3*PO BOX 1~N4*CITY | IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@N4" })
    void testInvalidGuidelineTransaction(String original, String replacement, String errors) throws Exception {
        String claim = String.join("~", VALID_CLAIM) + '~';
        String modified = claim.replaceFirst(Pattern.quote(original + '~'), replacement.isEmpty() ? "" : replacement + '~');
        assertNotEquals(claim, modified);
        assertEquals(Arrays.asList(errors.split(";")), validate(readGuideline(), modified.split("~")));
    }

    @Test
    void testAlternatesWithoutDistinctCodesUseStandard() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][AAA*1@9,,2]" + DICTIONARY.replace("AAA=[1,M]", "AAA=[1,M][1],.@"));
        assertEquals(Arrays.asList("AAA:1:3"), describe(schema.getStandard()));
        assertEquals(1, schema.getImplementation().getSequence().size());
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1", "AAA*2", "AAA*3"));
    }

    @Test
    void testChangedLengths() throws Exception {
        // Dictionary is 2 to 5. AAA02 is 3 to 4, or up to 8 with mask 1, and at least 1 with mask 2
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][BBB*1,M][CCC*1,M][DDD,M]"
                + "\n.SEGS\nAAA=[1][1;3:4]\nBBB=[1][1],..[:8]\nCCC=[1][1],..[1]\nDDD=[1][C1*1]"
                + "\n.COMS\nC1=[1][1],..[6:7]"
                + "\n.ELMS\n1=AN,2,5");
        EDISimpleType element = (EDISimpleType) schema.getType("E0001");
        assertEquals(1, element.getMinLength());
        assertEquals(8, element.getMaxLength());

        assertEquals(Collections.emptyList(),
                     validate(schema, "AAA*12345*1234", "BBB*12*12345678", "CCC*12*1", "DDD*12*12:123456"));
        assertEquals(Arrays.asList("DATA_ELEMENT_TOO_LONG@AAA1", "DATA_ELEMENT_TOO_LONG@AAA2",
                                   "DATA_ELEMENT_TOO_LONG@BBB1", "DATA_ELEMENT_TOO_LONG@BBB2",
                                   "DATA_ELEMENT_TOO_SHORT@CCC1",
                                   "DATA_ELEMENT_TOO_SHORT@DDD2"),
                     validate(schema, "AAA*123456*12345", "BBB*123456*123456789", "CCC*1*1", "DDD*12*12:12345"));
    }

    @Test
    void testLengthsNotChangedWithoutUse() throws Exception {
        // Neither the unused mask nor that of the unused segment have an effect
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][.BBB*1]"
                + "\n.SEGS\nAAA=[1],.[:9]\nBBB=[1],.[:9]\n.ELMS\n1=AN,2,5");
        assertEquals(5, ((EDISimpleType) schema.getType("E0001")).getMaxLength());
    }

    @Test
    void testMaskMakesMandatoryElementOptional() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][BBB,M][AAA*1@9,M][CCC*1,M]"
                + "\n.SEGS\nAAA=[1,M][2,M],.O.\nBBB=[2]\nCCC=[1,M][2],#O."
                + "\n.ELMS\n1=AN,1,5\n2=AN,1,5");
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1*2", "BBB*1", "AAA**2", "CCC**2"));
        // Still mandatory where the mask is not used
        assertEquals(Arrays.asList("REQUIRED_DATA_ELEMENT_MISSING@AAA1"),
                     validate(schema, "AAA**2", "BBB*1", "AAA**2", "CCC**2"));
        assertEquals(Arrays.asList("IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT@CCC1"),
                     validate(schema, "AAA*1*2", "BBB*1", "AAA**2", "CCC*1*2"));
    }

    @Test
    void testMaskChangesRepeatCount() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA*1,M][BBB,M]"
                + "\n.SEGS\nAAA=[1,M],.[::3]\nBBB=[1]\n.ELMS\n1=AN,1,5");
        assertEquals(3, ((EDIComplexType) schema.getType("AAA")).getReferences().get(0).getMaxOccurs());
        assertEquals(1, ((EDIComplexType) schema.getType("BBB")).getReferences().get(0).getMaxOccurs());
    }

    @Test
    void testMaskRemovesLimits() throws Exception {
        // No maximum length for the first element, and unlimited occurrences of the second
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA*1,M]\n.SEGS\nAAA=[1][1],.[:0].[::>1]\n.ELMS\n1=AN,1,5");
        assertEquals(Integer.MAX_VALUE, ((EDISimpleType) schema.getType("E0001")).getMaxLength());
        assertEquals(Integer.MAX_VALUE, ((EDIComplexType) schema.getType("AAA")).getReferences().get(1).getMaxOccurs());
        assertEquals(Collections.emptyList(), validate(schema, "AAA*123456789*12345"));
        assertEquals(Arrays.asList("DATA_ELEMENT_TOO_LONG@AAA2"), validate(schema, "AAA*123456789*123456"));
    }

    @Test
    void testMaskSelectsCompositeMask() throws Exception {
        // Mask 1 of the segment uses mask 1 of the composite, where the second component is not used
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][BBB*1,M]"
                + "\n.SEGS\nAAA=[1][C1]\nBBB=[1][C1],$.*1\n.COMS\nC1=[1][1],.\n.ELMS\n1=AN,1,5");
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1*1:2", "BBB*1*1"));
        assertEquals(Arrays.asList("IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT@BBB2"),
                     validate(schema, "AAA*1*1:2", "BBB*1*1:2"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "[AAA,M][.BBB,M]           | mandatory segment BBB marked as not used",
            "[AAA,M]{:5[.BBB,M]}       | mandatory loop BBB marked as not used",
            // Optional, or within a loop that is not used
            "[AAA,M][.BBB]             | ",
            "[AAA,M]{:5[.BBB][.AAA,M]} | " })
    void testMandatoryMarkedNotUsed(String transaction, String warning) {
        List<String> warnings = readWarnings(() -> {
            Schema schema = read(X12_HEADER + ".SETS\n850=" + transaction + DICTIONARY);

            if (warning != null) {
                assertEquals(Collections.emptyList(), validate(schema, "AAA*1", "BBB*1"));
                assertEquals(Arrays.asList("MANDATORY_SEGMENT_MISSING@SE"), validate(schema, "AAA*1"));

                // Not required once it is optional in the standard
                Schema optional = read(X12_HEADER + ".SETS\n850=" + transaction.replace(".BBB,M", ".BBB,O") + DICTIONARY);
                assertEquals(Collections.emptyList(), validate(optional, "AAA*1"));
                assertEquals(Arrays.asList("IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@BBB"), validate(optional, "AAA*1", "BBB*1"));
            }
        });

        if (warning == null) {
            assertEquals(Collections.emptyList(), warnings);
        } else {
            assertEquals(1, warnings.size());
            assertTrue(warnings.get(0).contains(warning), warnings.get(0));
        }
    }

    static final String[] VALID_ORDER = {
            "BEG*00*NE*PO1**20270104",
            "REF*VN*1",
            "ITD*01",
            "AMT*TT*100",
            "REF*DP*2",
            "FA1*DE",
            "FA2*AA*3",
            "N1*ST*SHIP TO",
            "PO1**10*EA***UP*012345678905",
            "MEA****EA:2",
            "PID*F",
            "CTT*1",
            "AMT*TT*100"
    };

    @Test
    void testPurchaseOrderGuidelineStructure() throws Exception {
        Schema schema = readOrderGuideline();
        EDIComplexType transaction = schema.getStandard();
        assertEquals(Arrays.asList("BEG:1:1", "CUR:0:1", "REF:0:" + Integer.MAX_VALUE, "PER:0:3", "SAC_LOOP:0:25",
                                   "ITD:0:" + Integer.MAX_VALUE, "AMT_LOOP:0:" + Integer.MAX_VALUE, "N1_LOOP:0:1",
                                   "PO1_LOOP:1:1000", "CTT_LOOP:0:1"),
                     describe(transaction));
        assertEquals(Arrays.asList("AMT:1:1", "REF:0:" + Integer.MAX_VALUE, "DTM:0:1", "FA1_LOOP:0:" + Integer.MAX_VALUE),
                     describe(child(transaction, 6)));
        assertEquals(25, ((EDIComplexType) schema.getType("PO1")).getReferences().size());
        assertEquals(15, ((EDIComplexType) schema.getType("C001")).getReferences().size());
        assertEquals(Arrays.asList("BEG", "REF", "ITD", "AMT_LOOP", "N1_LOOP", "PO1_LOOP", "CTT_LOOP"),
                     schema.getImplementation().getSequence().stream()
                             .map(EDITypeImplementation::getCode)
                             .collect(Collectors.toList()));
    }

    @Test
    void testValidPurchaseOrder() throws Exception {
        assertEquals(Collections.emptyList(), validate(readOrderGuideline(), VALID_ORDER));
    }

    @Test
    void testRulesNotEnforcedAreLogged() {
        List<String> warnings = readWarnings(SchemaReaderSEFTest::readOrderGuideline);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).endsWith(": .SEMREFS, .VALREFS"), warnings.get(0));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "BEG*00*NE*PO1**20270104 | BEG*00*NE*PO1*2*20270104 | IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT@BEG4",
            "REF*VN*1 | REF*VN*1~PER*IC*NAME | IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@PER",
            "REF*DP*2 | REF*VN*2 | IMPLEMENTATION_INVALID_CODE_VALUE@REF1",
            "N1*ST*SHIP TO | N1*BT*BILL TO | IMPLEMENTATION_INVALID_CODE_VALUE@N11",
            "PO1**10*EA***UP*012345678905 | PO1**10*EA | REQUIRED_DATA_ELEMENT_MISSING@PO16;REQUIRED_DATA_ELEMENT_MISSING@PO17",
            "MEA****EA:2 | MEA****EA | REQUIRED_DATA_ELEMENT_MISSING@MEA4",
            "MEA****EA:2 | MEA****LB:2 | IMPLEMENTATION_INVALID_CODE_VALUE@MEA4",
            "PID*F | '' | IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES@CTT",
            "CTT*1~AMT*TT*100 | '' | IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES@SE",
            "CTT*1~AMT*TT*100 | CTT*1~AMT*TT*100*C | IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT@AMT3" })
    void testInvalidPurchaseOrder(String original, String replacement, String errors) throws Exception {
        String order = String.join("~", VALID_ORDER) + '~';
        String modified = order.replaceFirst(Pattern.quote(original + '~'), replacement.isEmpty() ? "" : replacement + '~');
        assertNotEquals(order, modified);
        assertEquals(Arrays.asList(errors.split(";")), validate(readOrderGuideline(), modified.split("~")));
    }

    static Schema readOrderGuideline() throws EDISchemaException {
        return SchemaFactory.newFactory()
                .createSchema(SchemaReaderSEFTest.class.getResource("/sef/850-guideline.sef"));
    }

    static List<String> readWarnings(Executable action) {
        List<String> messages = Collections.synchronizedList(new ArrayList<>());
        Logger logger = Logger.getLogger(SchemaReaderSEF.class.getName());
        long thread = Thread.currentThread().getId();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord logged) {
                if (Thread.currentThread().getId() == thread) {
                    messages.add(logged.getMessage());
                }
            }

            @Override
            public void flush() {
                // Nothing is buffered
            }

            @Override
            public void close() {
                // Nothing to close
            }
        };

        logger.addHandler(handler);

        try {
            assertDoesNotThrow(action);
        } finally {
            logger.removeHandler(handler);
        }

        return messages;
    }

    @Test
    void testRequiredByGuideline() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M][!BBB]" + DICTIONARY);
        assertEquals(Arrays.asList("AAA:1:1", "BBB:0:1"), describe(schema.getStandard()));
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1", "BBB*1"));
        assertEquals(Arrays.asList("IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE@SE"), validate(schema, "AAA*1"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // Parent is mandatory, so the nested level is also
            "[HL,M] | [HL,M] | A:1:2,B:1:6",
            // Nested level is only required within the optional parent
            "[HL]   | [HL,M] | A:0:2,B:0:6",
            "[HL]   | [!HL]  | A:0:2,B:0:6",
            "[!HL]  | [!HL]  | A:1:2,B:1:6",
            // Nested level can not be used without its parent
            "[.HL]  | [HL,M] | ''" })
    void testNestedHierarchicalLevels(String parent, String nested, String expected) throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA,M]{A:2" + parent + "{B:3" + nested + "}}"
                + "\n.SEGS\nAAA=[1]\nHL=[628][734][735]\n.ELMS\n1=AN,1,5\n628=AN,1,12\n734=AN,1,12\n735=ID,1,2"
                + "\n.CODES\n735=20,22%[20]+850/2///3[22]+850/3///3");
        assertEquals(expected,
                     schema.getImplementation().getSequence().stream()
                             .skip(1)
                             .map(type -> type.getCode() + ':' + type.getMinOccurs() + ':' + type.getMaxOccurs())
                             .collect(Collectors.joining(",")));
    }

    @Test
    void testAlternatesIdentifiedByComponent() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850={A:1[AAA,M]}{B:1-10[AAA,M]}"
                + "\n.SEGS\nAAA=[1][C1,M]\n.COMS\nC1=[1][2,M]\n.ELMS\n1=AN,1,5\n2=ID,1,2"
                + "\n.CODES\n2=X,Y%[X]+850/1///2-2[Y]+850/2///2-2");
        Discriminator discriminator = ((LoopImplementation) schema.getImplementation().getSequence().get(1)).getDiscriminator();
        assertEquals(2, discriminator.getElementPosition());
        assertEquals(2, discriminator.getComponentPosition());
        assertEquals(Collections.singleton("Y"), discriminator.getValueSet());
        assertEquals(Arrays.asList("A", "B"), readLoops(schema, "AAA*1*1:X", "AAA*1*1:Y"));
    }

    @Test
    void testLoopNamedAsElementType() throws Exception {
        // The type of element 1 is also named E0001
        Schema schema = read(X12_HEADER + ".SETS\n850={E0001:1[AAA,M]}[!BBB]\n.SEGS\nAAA=[1]\nBBB=[1]\n.ELMS\n1=AN,1,5");
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1", "BBB*1"));
        assertEquals(Collections.singletonList("E0001"), readLoops(schema, "AAA*1", "BBB*1"));
    }

    @Test
    void testAlphabeticElementWithCodes() throws Exception {
        String sef = X12_HEADER + ".SETS\n850=[AAA][BBB]\n.SEGS\nAAA=[1]\nBBB=[1]\n.ELMS\n1=A,1,5\n.CODES\n";
        // Any code is allowed in AAA
        Schema schema = read(sef + "1=A%[]+850/1///1[A]+850/2///1");
        assertEquals(Collections.emptyList(), validate(schema, "AAA*B", "BBB*A"));
        assertEquals(Arrays.asList("INVALID_CHARACTER_DATA@AAA1", "IMPLEMENTATION_INVALID_CODE_VALUE@BBB1"),
                     validate(schema, "AAA*1", "BBB*B"));
        assertEquals(Collections.singletonList("INVALID_CODE_VALUE@AAA1"), validate(read(sef + "1=A"), "AAA*B"));
    }

    @Test
    void testOptionalDiscriminatorMissing() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850=[AAA][AAA@2]\n.SEGS\nAAA=[1,M][2]\n.ELMS\n1=AN,1,5\n2=ID,1,2"
                + "\n.CODES\n2=X,Y%[X]+850/1///2[Y]+850/2///2");
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1*X", "AAA*1*Y"));
        assertEquals(Collections.singletonList("IMPLEMENTATION_UNUSED_SEGMENT_PRESENT@AAA"), validate(schema, "AAA*1"));
    }

    @Test
    void testAlternateLoopsWithoutDistinctCodesUseStandard() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n850={:1[AAA,M][BBB]}{:1-20[AAA,M][BBB]}"
                + "\n.SEGS\nAAA=[1][C1]\nBBB=[1]\n.COMS\nC1=[1][1]\n.ELMS\n1=AN,1,5");
        assertEquals(1, schema.getImplementation().getSequence().size());
        assertEquals(Collections.emptyList(), validate(schema, "AAA*1*1:2", "BBB*1", "AAA*1*1:2", "BBB*1"));
    }

    @Test
    void testAlternateContentAtOtherPositionMerged() throws Exception {
        // BBB is at a different position in each of the alternates
        Schema schema = read(X12_HEADER + ".SETS\n100={:1[AAA,M][BBB]}{:1-20[AAA,M]+15[BBB]}" + DICTIONARY);
        assertEquals(Arrays.asList("AAA:1:1", "BBB:0:1"), describe(child(schema.getStandard(), 0)));
    }

    @Test
    void testAlternateContentOrderedByPosition() throws Exception {
        // The second alternate omits BBB and has CCC, which is between BBB and DDD
        Schema schema = read(X12_HEADER + ".SETS\n100={:1[AAA,M][BBB,M][DDD,M]}{:1-30[AAA@4]+15[CCC,M]+5[DDD,,5]}"
                + "\n.SEGS\nAAA=[1]\nBBB=[1]\nCCC=[1]\nDDD=[1]\n.ELMS\n1=ID,1,2\n.CODES\n1=A,B%[A]+100/1///1[B]+100/4///1");
        assertEquals(Arrays.asList("AAA:1:1", "BBB:0:1", "CCC:0:1", "DDD:0:5"), describe(child(schema.getStandard(), 0)));
        assertEquals(Arrays.asList("AAA_LOOP-1", "AAA_LOOP-2"),
                     schema.getImplementation().getSequence().stream()
                             .map(EDITypeImplementation::getCode)
                             .collect(Collectors.toList()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "[(1)2:3{X}]+100/1///1             | 2,3,X",
            "[*{X}]+100/1///1                  | 1,2,3,4,X",
            "[-2,3]+100/1///1                  | 1,4",
            "[-4][#1,4]+100/1///1              | 1,2,3,4",
            "[1,2][#1,-2]+200/1///1+100/1///1  | 1",
            "[1]+//AAA//1[2]+100/1///1         | 2",
            "[1]+//AAA//1                      | 1",
            "[1]+///1/                         | 1",
            "[1]+200/1///1                     | 1,2,3,4",
            "[1][#1]+100/1///1                 | 1",
            "[AY:BB]+100/1///1                | AY,AZ,BA,BB",
            "[*]                               | 1,2,3,4" })
    void testCodeSets(String codeSets, String expected) {
        SEFCodes codes = new SEFCodes(new SEFRecord("1:4%" + codeSets, 1, 0), "100", new SEFLimits());
        assertEquals(new HashSet<>(Arrays.asList(expected.split(","))),
                     codes.getValues("100/1///1", "//AAA//1", "///1/").keySet());
    }

    @Test
    void testPartitionedCodeSets() {
        // Example from the SEF specification
        SEFCodes codes = new SEFCodes(new SEFRecord("AMM,AMP,BAG,BAL,SLP,SRW,WRP|01,04,07,10,48:55"
                + "%[AMM,AMP|01,07,50,53]+1/1///1[#1|SLP]+1/2///1[#2|MIX,SRW|54]+1/3///1", 1, 0), "1", new SEFLimits());
        assertEquals(2 + 2 * 4, codes.getValues("1/1///1").size());
        assertEquals(3 + 3 * 4, codes.getValues("1/2///1").size());
        assertEquals(5 + 5 * 5, codes.getValues("1/3///1").size());
        assertTrue(codes.getValues("1/3///1").containsKey("MIX54"));
        assertTrue(codes.getStandardValues().containsKey("MIX54"));
    }

    @Test
    void testEmptyCodeSetAllowsAnyValue() {
        SEFCodes codes = new SEFCodes(new SEFRecord("1:4%[]+1/1///1", 1, 0), "1", new SEFLimits());
        assertTrue(codes.getValues("1/1///1").isEmpty());
        assertTrue(codes.getStandardValues().isEmpty());
        assertEquals(4, codes.getValues("1/2///1").size());
    }

    @Test
    void testTransactionSetSelectedByTransactionType() throws Exception {
        SchemaFactory factory = SchemaFactory.newFactory();
        String sef = X12_HEADER + ".SETS\n810=[BBB,M]\n850=[AAA,M]" + DICTIONARY;

        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(stream(interchange("AAA*1")))) {
            while (reader.next() != EDIStreamEvent.START_TRANSACTION) {
                // Continue to the transaction
            }

            reader.setTransactionSchema(factory.createSchema(stream(sef), reader.getTransactionType()));

            while (reader.hasNext()) {
                assertFalse(reader.next().isError());
            }
        }
    }

    static final String[] VALID_CLAIM = {
            "BHT*0019",
            "NM1*41*2*SUBMITTER",
            "PER*IC*CONTACT",
            "NM1*40*2*RECEIVER",
            "HL*1**20*1",
            "NM1*85*2*BILLING",
            "N3*1 MAIN STREET",
            "REF*EI*123456789",
            "REF*0B*LICENSE",
            "REF*1G*UPIN",
            "NM1*87*2*PAY TO",
            "N3*PO BOX 1",
            "HL*2*1*22*0",
            "SBR*P",
            "CLM*A1*100",
            "CLM*A2*200*1",
            "HL*3**20*1",
            "NM1*85*2*BILLING",
            "N3*2 MAIN STREET",
            "REF*SY*987654321"
    };

    // Small files that describe very large structures

    static final String TEXT_ELEMENT = "\n.ELMS\n1=AN,1,5\n";

    static void assertRejected(String message, String sef) {
        EDISchemaException thrown = assertTimeoutPreemptively(Duration.ofSeconds(20),
                                                              () -> assertThrows(EDISchemaException.class, () -> read(sef)));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
    }

    static String repeat(String value, int count) {
        return String.join("", Collections.nCopies(count, value));
    }

    static String codes(String codes) {
        return X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\nAAA=[1]" + TEXT_ELEMENT + ".CODES\n1=" + codes;
    }

    @Test
    void testDictionaryCodesShared() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100=[AAA*1]\n.SEGS\nAAA={999[1]},." + TEXT_ELEMENT
                + ".CODES\n1=00000:99998");
        LoopImplementation transaction = (LoopImplementation) schema.getImplementation();
        SegmentImplementation segment = (SegmentImplementation) transaction.getSequence().get(0);
        assertEquals(99_999, ((ElementImplementation) segment.getSequence().get(0)).getValueSet().size());

        // Fails for lack of memory when each element has its own copy
        Schema unmasked = read(X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\nAAA={999[1]}" + TEXT_ELEMENT
                + ".CODES\n1=00000:99998");
        assertNull(unmasked.getImplementation());
    }

    @Test
    void testTotalCodesLimited() {
        assertRejected("Too many code values", codes("00000:99998" + repeat("|A", 20)));
        assertRejected("Too many code values", codes("00000:99998%" + repeat("[*]", 20)));
        assertRejected("Too many code values", codes("A%" + repeat("[-00000:99998]", 20)));
        assertRejected("Too many code values", codes("0000:9999|" + repeat("A", 10_000)));
    }

    @Test
    void testCodeSetSharedByLocations() throws Exception {
        StringBuilder locations = new StringBuilder("0000:9999%[*{X}]");
        for (int i = 1; i <= 500; i++) {
            locations.append("+100/").append(i).append("///1");
        }
        EDISimpleType element = (EDISimpleType) read(codes(locations.toString())).getType("E0001");
        assertEquals(10_001, element.getValueSet().size());
    }

    @ParameterizedTest
    @ValueSource(strings = { "[AAA@1][AAA@2]", "{[AAA@1]}{[AAA@2]}" })
    void testCodeComparisonsLimited(String alternates) {
        // Every element has the same ordinal number, and the last code is the only one in common
        String sef = X12_HEADER + ".SETS\n100=" + alternates + "\n.SEGS\nAAA={999[1@5]}" + TEXT_ELEMENT
                + ".CODES\n1=A%[00000:59998,Z]+100/1///5[A0000:F9998,Z]+100/2///5";
        assertRejected("Too many comparisons between alternates", sef);
    }

    @Test
    void testMergeComparisonsLimited() {
        StringBuilder sets = new StringBuilder();
        StringBuilder segments = new StringBuilder();
        for (String prefix : Arrays.asList("B", "C")) {
            sets.append("{[AAA]");
            for (int i = 0; i < 10_000; i++) {
                sets.append('[').append(prefix).append(i).append(']');
                segments.append(prefix).append(i).append("=[1]\n");
            }
            sets.append('}');
        }
        assertRejected("Too many comparisons between alternates",
                       X12_HEADER + ".SETS\n100=" + sets + "\n.SEGS\nAAA=[1]\n" + segments + TEXT_ELEMENT);
    }

    @Test
    void testTotalItemsLimited() {
        String dictionary = "\n.SEGS\nAAA={999[C1]}\nBBB=[1]\n.COMS\nC1={999[1]}" + TEXT_ELEMENT;
        assertRejected("more than 250000 loops, segments, and elements", X12_HEADER + ".SETS\n100=[AAA]" + dictionary);
        assertRejected("more than 250000 loops, segments, and elements",
                       X12_HEADER + ".SETS\n100=" + repeat("{[BBB]}", 90_000) + dictionary);
        // The product is more than the maximum of an integer
        assertRejected("more than 250000 loops, segments, and elements",
                       X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\nAAA=" + repeat("[C1]", 46_341)
                               + "\n.COMS\nC1=" + repeat("[1]", 46_341) + TEXT_ELEMENT);
    }

    /**
     * Each AAA loop is identified by its code, but not the XXX loops within it.
     * Those have the content of the standard, merged from every XXX loop.
     */
    static String nestedDefaults(int count) {
        StringBuilder sets = new StringBuilder();
        StringBuilder segments = new StringBuilder();
        StringBuilder codeSets = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            sets.append("{[AAA@").append(i * 10).append("]{[XXX][S").append(i).append("]}{[XXX]}}");
            segments.append('S').append(i).append("=[2]\n");
            codeSets.append("[{C").append(i).append("}]+100/").append(i * 10).append("///1");
        }
        return X12_HEADER + ".SETS\n100=" + sets + "\n.SEGS\nAAA=[1]\nXXX=[2]\n" + segments
                + ".ELMS\n1=ID,1,9\n2=AN,1,5\n.CODES\n1=A%" + codeSets;
    }

    @Test
    void testDefaultImplementationsLimited() throws Exception {
        LoopImplementation transaction = (LoopImplementation) read(nestedDefaults(3)).getImplementation();
        assertEquals(3, transaction.getSequence().size());
        LoopImplementation inner = (LoopImplementation) ((LoopImplementation) transaction.getSequence().get(0)).getSequence().get(1);
        assertEquals(4, inner.getSequence().size());

        assertRejected("more than 250000 loops, segments, and elements", nestedDefaults(1_500));
    }

    @Test
    void testNestingLimited() throws Exception {
        String segments = "\n.SEGS\nAAA=[1]" + TEXT_ELEMENT;
        assertNotNull(read(X12_HEADER + ".SETS\n100=" + repeat("{[AAA]", 100) + repeat("}", 100) + segments));
        assertRejected("Loops are nested more than 100 levels deep",
                       X12_HEADER + ".SETS\n100=" + repeat("{[AAA]", 101) + repeat("}", 101) + segments);

        String pattern = X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\nAAA=";
        assertNotNull(read(pattern + repeat("{1", 100) + "[1]" + repeat("}", 100) + TEXT_ELEMENT));
        assertRejected("Patterns are nested more than 100 levels deep",
                       pattern + repeat("{1", 101) + "[1]" + repeat("}", 101) + TEXT_ELEMENT);
    }

    @Test
    void testManyLoopsWithSameFirstSegment() {
        String sef = X12_HEADER + ".SETS\n100=" + repeat("{[AAA]}{[BBB]}", 25_000) + DICTIONARY;
        Schema schema = assertTimeoutPreemptively(Duration.ofSeconds(20), () -> read(sef));
        assertTrue(schema.getType("AAA_LOOP_25000") instanceof EDIComplexType);
        assertNull(schema.getType("AAA_LOOP_25001"));
    }

    @Test
    void testGeneratedLoopNameAlreadyUsed() throws Exception {
        Schema schema = read(X12_HEADER + ".SETS\n100={AAA_LOOP_2[AAA]}{[BBB]}{[AAA]}{[BBB]}{[AAA]}" + DICTIONARY);
        assertEquals(Arrays.asList("AAA_LOOP_2:0:1", "BBB_LOOP:0:1", "AAA_LOOP:0:1", "BBB_LOOP_2:0:1", "AAA_LOOP_3:0:1"),
                     describe(schema.getStandard()));
    }

    @Test
    void testLongIdentifierRejected() {
        assertRejected("Identifier is too long in .SEGS record",
                       X12_HEADER + ".SETS\n100=[AAA]\n.SEGS\n" + repeat("A", 256) + "=[1]" + TEXT_ELEMENT);
    }

    @Test
    void testManyEmptyMasks() throws Exception {
        assertNotNull(read(X12_HEADER + ".SETS\n100=[AAA*2]\n.SEGS\nAAA={999[1]}" + repeat(",", 200_000) + TEXT_ELEMENT));
    }

    static Schema readGuideline() throws EDISchemaException {
        return SchemaFactory.newFactory()
                .createSchema(SchemaReaderSEFTest.class.getResource("/sef/837-guideline.sef"));
    }

    static List<String> readLoops(Schema schema, String... segments) throws Exception {
        List<String> loops = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(stream(interchange(segments)))) {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    reader.setTransactionSchema(schema);
                } else if (event == EDIStreamEvent.START_LOOP) {
                    loops.add(reader.getReferenceCode());
                }
            }
        }

        return loops;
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

    static String interchange(String... segments) {
        return "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *270104*0100*U*00401*000000001*0*T*:~"
                + "GS*PO*SENDER*RECEIVER*20270104*0100*1*X*004010~"
                + "ST*850*0001~"
                + String.join("~", segments)
                + "~SE*" + (segments.length + 2) + "*0001~GE*1*1~IEA*1*000000001~";
    }

    static List<String> validate(Schema schema, String... segments) throws Exception {
        List<String> errors = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream(interchange(segments)))) {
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
