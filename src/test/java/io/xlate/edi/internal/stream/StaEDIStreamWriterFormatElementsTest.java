package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.xml.stream.XMLStreamWriter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDINamespaces;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;

/**
 * Verifies that elements are padded and then validated when FORMAT_ELEMENTS is enabled.
 */
class StaEDIStreamWriterFormatElementsTest {

    static final String TRANSACTION_SCHEMA = "<schema xmlns=\"http://xlate.io/EDISchema/v4\">"
            + "<transaction><sequence><segment type=\"S01\"/></sequence></transaction>"
            + "<elementType name=\"E001\" base=\"string\" minLength=\"2\" maxLength=\"3\">"
            + "<version minVersion=\"X.005000\" minLength=\"5\" maxLength=\"6\"/>"
            + "</elementType>"
            + "<segmentType name=\"S01\"><sequence><element type=\"E001\"/></sequence></segmentType>"
            + "</schema>";

    EDIOutputFactory factory;
    List<String> errors;
    ByteArrayOutputStream stream;

    @BeforeEach
    void setup() {
        factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        errors = new ArrayList<>();
        stream = new ByteArrayOutputStream();
    }

    void reportErrors() {
        factory.setErrorReporter((error, writer, location, data, typeReference) -> errors.add(
                location.getSegmentTag() + location.getElementPosition() + " " + error + " " + data));
    }

    EDIStreamWriter startInterchange() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaFactory.newFactory().getControlSchema(Standards.X12, new String[] { "00501" }));
        writer.startInterchange();
        return writer;
    }

    static void isa(EDIStreamWriter writer, String senderQualifier, String date, String reference) throws EDIStreamException {
        write(writer, "ISA", "00", " ", "00", " ", senderQualifier, "SENDER", "ZZ", "RECEIVER",
              date, "1430", "^", "00501", reference, "0", "P", ":");
    }

    @Test
    void testPaddedValuesValid() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startInterchange();
        isa(writer, "ZZ", "200301", "1");
        write(writer, "GS", "FA", "S", "R", "20200301", "1430", "1", "X", "005010");
        write(writer, "GE", "0", "1");
        write(writer, "IEA", "1", "1"); // Reference matches after both are padded
        writer.endInterchange();

        assertEquals(Collections.emptyList(), errors);
        assertEquals("ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *200301*1430*^*00501*000000001*0*P*:~"
                + "GS*FA*S *R *20200301*1430*1*X*005010~GE*0*1~IEA*1*000000001~", stream.toString());
    }

    @Test
    void testInvalidValuesReported() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startInterchange();
        isa(writer, "??", "209999", "1");
        write(writer, "GS", "FA", "SENDER", "RECEIVER-IS-TOO-LONG", "20200301", "1430", "1", "X", "005010");
        write(writer, "GE", "A", "1");
        write(writer, "IEA", "7", "99");
        writer.endInterchange();

        assertEquals(Arrays.asList("ISA5 INVALID_CODE_VALUE ??",
                                   "ISA9 INVALID_DATE 209999",
                                   "GS3 DATA_ELEMENT_TOO_LONG RECEIVER-IS-TOO-LONG",
                                   "GE1 INVALID_CHARACTER_DATA A",
                                   "IEA1 CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT 7",
                                   "IEA2 CONTROL_REFERENCE_MISMATCH 000000099"),
                     errors);
    }

    @Test
    void testInvalidValueThrown() throws Exception {
        EDIStreamWriter writer = startInterchange();
        writer.writeStartSegment("ISA");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, () -> writer.writeElement("9"));
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, thrown.getError());
        writer.endElement();
        writer.writeElement("OTHER");
        assertEquals("9 ", thrown.getData().toString()); // Unchanged by later elements
    }

    @ParameterizedTest
    @CsvSource({
                 "004010, A, 'A '",
                 "005010, A, 'A    '",
    })
    void testPaddedToMinimumLengthOfVersion(String version, String value, String expected) throws Exception {
        Schema transaction = SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(TRANSACTION_SCHEMA.getBytes(StandardCharsets.UTF_8)));
        reportErrors();
        EDIStreamWriter writer = startInterchange();
        writer.setTransactionSchema(transaction);
        isa(writer, "ZZ", "200301", "1");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", version);
        write(writer, "ST", "000", "0001");
        write(writer, "S01", value);
        write(writer, "SE", "3", "0001");
        writer.flush();

        assertEquals(Collections.emptyList(), errors);
        assertEquals("S01*" + expected, stream.toString().split("~")[3]);
    }

    @ParameterizedTest
    @CsvSource({
            // Dictionary minimum is 3, raised to 5 by the guideline for the first element
            "AAA=[1;5:6][1], A*B, 'A    *B  '",
            // Lowered to 1 for the first element only
            "AAA=[1;1:6][1], A*B, 'A*B  '",
            // Raised by a mask, for text and for a number
            "'AAA=[1][2],.[5:6].[4:6]', A*7, 'A    *0007'",
            // Raised for a component
            "'AAA=[1][C1]\n.COMS\nC1=[1;5:6][1]', A*B:C, 'A  *B    :C  '",
            // Not changed
            "AAA=[1][2], A*7, 'A  *07'"
    })
    void testPaddedToMinimumLengthOfGuideline(String segment, String values, String expected) throws Exception {
        String sef = ".VER 1.61\n.INI\nTEST,,004 010,X,X12-4010,Test\n"
                + ".SETS\n850=[AAA" + (segment.contains(",.[") ? "*1" : "") + ",M]\n.SEGS\n" + segment
                + "\n.ELMS\n1=AN,3,6\n2=N0,2,6";
        Schema transaction = SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(sef.getBytes(StandardCharsets.UTF_8)));

        for (boolean streamed : new boolean[] { false, true }) {
            setup();
            reportErrors();
            EDIStreamWriter writer = startInterchange();
            writer.setTransactionSchema(transaction);
            isa(writer, "ZZ", "200301", "1");
            write(writer, "GS", "PO", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "004010");
            write(writer, "ST", "850", "0001");
            writer.writeStartSegment("AAA");

            for (String value : values.split("\\*")) {
                if (!streamed && !value.contains(":")) {
                    writer.writeElement(value);
                    continue;
                }

                writer.writeStartElement();

                if (!value.contains(":")) {
                    writer.writeElementData(value);
                } else {
                    for (String component : value.split(":")) {
                        if (streamed) {
                            writer.startComponent();
                            writer.writeElementData(component);
                            writer.endComponent();
                        } else {
                            writer.writeComponent(component);
                        }
                    }
                }

                writer.endElement();
            }

            writer.writeEndSegment();
            write(writer, "SE", "3", "0001");
            writer.flush();

            assertEquals(Collections.emptyList(), errors);
            assertEquals("AAA*" + expected, stream.toString().split("~")[3]);
        }
    }

    /** The implementation is not known until the second element, which has the code of each alternate loop */
    @ParameterizedTest
    @CsvSource({
            // Dictionary minimum is 3, but the standard allows 1 because of BBB
            "'AAA=[1][2,M][1]', A*X*B, 'A  *X*B  ', ",
            "'AAA=[1][2,M][1]', A*Y*B, 'A  *Y*B  ', ",
            // Raised by the guideline
            "'AAA=[1;5:6][2,M][1]', A*X*B, 'A    *X*B  ', ",
            // Component of a composite
            "'AAA=[C1][2,M][1]', A:C*X*B, 'A  :C    *X*B  ', ",
            // Different for each alternate, so padded to the shortest
            "'AAA=[1][2,M][1],.[5:6]..,.[4:6]..', A*Y*B, 'A   *Y*B  ', ",
            "'AAA=[1][2,M][1],.[5:6]..,.[4:6]..', A*X*B, 'A   *X*B  ', 'AAA1 DATA_ELEMENT_TOO_SHORT A   '",
            // Not used by the second alternate
            "'AAA=[1][2,M][1],...,!..', A*X*B, 'A  *X*B  ', "
    })
    void testPaddedToMinimumLengthOfGuidelineBeforeDiscriminator(String segment, String values, String expected, String error) throws Exception {
        String masks = segment.contains("],") ? "*1,*2" : ",";
        String sef = ".VER 1.61\n.INI\nTEST,,004 010,X,X12-4010,Test\n"
                + ".SETS\n850={A:1[AAA" + masks.split(",", -1)[0] + ",M]}{B:1-10[AAA" + masks.split(",", -1)[1] + ",M]}[BBB]\n"
                + ".SEGS\n" + segment + "\nBBB=[1;1:6]\n.COMS\nC1=[1][1;5:6]\n"
                + ".ELMS\n1=AN,3,6\n2=ID,1,2\n"
                + ".CODES\n2=X,Y%[X]+850/1///2[Y]+850/2///2";
        Schema transaction = SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(sef.getBytes(StandardCharsets.UTF_8)));

        reportErrors();
        EDIStreamWriter writer = startInterchange();
        writer.setTransactionSchema(transaction);
        isa(writer, "ZZ", "200301", "1");
        write(writer, "GS", "PO", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "004010");
        write(writer, "ST", "850", "0001");
        write(writer, "AAA", Arrays.stream(values.split("\\*"))
                .map(value -> value.contains(":") ? value.split(":") : value)
                .toArray());
        writer.flush();

        assertEquals("AAA*" + expected, stream.toString().split("~")[3]);
        assertEquals(error == null ? Collections.emptyList() : Collections.singletonList(error), errors);
    }

    static final String STREAMED_SCHEMA = "<schema xmlns=\"http://xlate.io/EDISchema/v4\">"
            + "<transaction><sequence><segment type=\"S01\"/></sequence></transaction>"
            + "%s"
            + "<elementType name=\"E001\" base=\"string\" minLength=\"5\" maxLength=\"5\">"
            + "<version minVersion=\"X.005000\" minLength=\"2\" maxLength=\"6\"/>"
            + "</elementType>"
            + "<elementType name=\"E002\" base=\"numeric\" minLength=\"4\" maxLength=\"6\"/>"
            + "<compositeType name=\"C001\"><sequence><element type=\"E001\"/><element type=\"E002\"/></sequence></compositeType>"
            + "<segmentType name=\"S01\"><sequence><element type=\"E001\"/><element type=\"E002\" maxOccurs=\"3\"/>"
            + "<composite type=\"C001\"/></sequence></segmentType>"
            + "</schema>";

    static final String IMPLEMENTATION = "<implementation><sequence><segment type=\"S01\"><sequence>"
            + "<element position=\"1\"/><element position=\"2\"/><composite position=\"3\"/>"
            + "</sequence></segment></sequence></implementation>";

    EDIStreamWriter startTransaction(String implementation) throws Exception {
        String schema = String.format(STREAMED_SCHEMA, implementation);
        EDIStreamWriter writer = startInterchange();
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8))));
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00501", "000000001", "0", "P", ":");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        return writer;
    }

    String lastSegment(EDIStreamWriter writer) throws EDIStreamException {
        writer.flush();
        String output = stream.toString();
        return output.substring(output.indexOf("S01"));
    }

    @Test
    void testStreamedValuesPadded() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement().writeElementData("A").endElement();
        writer.writeStartElement().writeElementData("-").writeElementData(new char[] { 'x', '1', '2' }, 1, 3).endElement();
        writer.writeRepeatElement().writeElementData("3").endElement();
        writer.writeStartElement();
        writer.startComponent().writeElementData("B").endComponent();
        writer.startComponent().writeElementData("7").endComponent();
        writer.endElement();
        writer.writeEndSegment();

        assertEquals("S01*A *-0012^0003*B :0007~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testStreamedValuesPaddedWithTruncation() throws Exception {
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, true);
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement().endElement();
        writer.writeStartElement().writeElementData("").endElement();
        writer.writeStartElement();
        writer.startComponent().endComponent();
        writer.startComponent().writeElementData("7").endComponent();
        writer.endElement();
        writer.writeEndSegment();

        assertEquals("S01***:0007~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testStreamedValuesWrittenWhenNotEnded() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeElement("AB");
        writer.writeStartElement().writeElementData("1"); // Ended by the repeat
        writer.writeRepeatElement().writeElementData("2").endElement();
        writer.writeStartElement();
        writer.writeComponent("AB");
        writer.startComponent().writeElementData("7"); // Ended by the element
        writer.endElement();
        writer.writeEndSegment();
        assertEquals("S01*AB*0001^0002*AB:0007~", lastSegment(writer));

        stream.reset();
        writer.writeStartSegment("S01");
        writer.writeStartElement().writeElementData("A"); // Ended by the segment
        writer.writeEndSegment();
        assertEquals("S01*A ~", lastSegment(writer));
    }

    @Test
    void testStreamedInvalidValuesReported() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement().writeElementData("TOO-LONG").endElement();
        writer.writeStartElement().writeElementData("X").endElement();
        writer.writeEmptyElement();
        writer.writeStartElement().writeElementData("EXTRA").endElement();
        writer.writeEndSegment();

        assertEquals("S01*TOO-LONG*000X**EXTRA~", lastSegment(writer));
        assertEquals(Arrays.asList("S011 DATA_ELEMENT_TOO_LONG TOO-LONG",
                                   "S012 INVALID_CHARACTER_DATA 000X",
                                   "S014 TOO_MANY_DATA_ELEMENTS EXTRA"),
                     errors);
    }

    @Test
    void testStreamedInvalidValueNotWrittenWhenThrown() throws Exception {
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement().writeElementData("TOO-LONG");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endElement);

        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, thrown.getError());
        assertEquals("TOO-LONG", thrown.getData().toString());
        assertEquals("S01*", lastSegment(writer));
    }

    @Test
    void testStreamedDelimiterRejectedImmediately() throws Exception {
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement();
        char[] text = { 'A', '*' };
        assertThrows(IllegalArgumentException.class, () -> writer.writeElementData("A*"));
        assertThrows(IllegalArgumentException.class, () -> writer.writeElementData(text, 0, 2));
        writer.writeElementData("AB").endElement();
        writer.writeEndSegment();
        assertEquals("S01*AB~", lastSegment(writer));
    }

    @Test
    void testStreamedDelimiterReleased() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaFactory.newFactory().getControlSchema(Standards.EDIFACT, new String[] { "UNOA", "3" }));
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent("UNOA").writeComponent("3").endElement();
        writer.writeElement("SENDER").writeElement("RECEIVER");
        writer.writeStartElement().writeComponent("200301").writeComponent("1430").endElement();
        writer.writeElement("1");
        writer.writeEndSegment();
        writer.writeStartSegment("UNH");
        writer.writeStartElement().writeElementData("A+B").writeElementData("'").endElement();
        writer.writeStartElement().writeComponent("CONTRL").writeComponent("D").writeComponent("3").writeComponent("UN").endElement();
        writer.writeEndSegment();
        writer.flush();

        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301:1430+1'UNH+A?+B?'+CONTRL:D:3:UN'", stream.toString());
        assertEquals(Collections.emptyList(), errors);
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testReleaseCharacterElementWritten(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaFactory.newFactory().getControlSchema(Standards.X12, new String[] { "00704" }));
        writer.startInterchange();
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00704", "000000001", "0", "P", ":");
        writer.writeStartSegment("ISX");
        if (streamed) {
            writer.writeStartElement().writeElementData("?").endElement();
        } else {
            writer.writeElement("?");
        }
        writer.writeEndSegment();
        writer.flush();

        assertEquals("ISX*?", stream.toString().split("~")[1]);
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testXMLStreamWriterValuesPadded() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        XMLStreamWriter xml = factory.createXMLStreamWriter(writer);
        xml.setPrefix("s", EDINamespaces.SEGMENTS);
        xml.setPrefix("e", EDINamespaces.ELEMENTS);
        xml.setPrefix("l", EDINamespaces.LOOPS);
        xml.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        xml.writeStartElement(EDINamespaces.SEGMENTS, "S01");
        xml.writeStartElement(EDINamespaces.ELEMENTS, "S0101");
        xml.writeCharacters("A");
        xml.writeEndElement();
        xml.writeStartElement(EDINamespaces.ELEMENTS, "S0102");
        xml.writeCharacters("1");
        xml.writeCharacters("2");
        xml.writeEndElement();
        xml.writeEndElement();

        assertEquals("S01*A *0012~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    @ParameterizedTest
    @CsvSource({
                 "true, 'S01*A *0001~'",
                 "false, 'S01*AB*0001~'"
    })
    void testImplementationUsesLengthsOfVersion(boolean format, String expected) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = startTransaction(IMPLEMENTATION);
        write(writer, "S01", format ? "A" : "AB", "0001");

        assertEquals(expected, lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);

        stream.reset();
        write(writer, "S01", "ABCDEF", "0001"); // Exceeds only the maximum of the default version
        assertEquals("S01*ABCDEF*0001~", lastSegment(writer));
        assertEquals(Collections.emptyList(), withoutSegmentErrors());
    }

    List<String> withoutSegmentErrors() {
        List<String> remaining = new ArrayList<>(errors);
        remaining.removeIf(error -> error.contains("SEGMENT_EXCEEDS_MAXIMUM_USE"));
        return remaining;
    }

    @Test
    void testSignWithoutDigitsNotPadded() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        write(writer, "S01", "AB", "-");

        assertEquals("S01*AB*-~", lastSegment(writer));
        assertEquals(Collections.singletonList("S012 DATA_ELEMENT_TOO_SHORT -"), errors);
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testCompletedComponentsNotValidatedAgain(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001");
        writer.writeStartElement().writeComponent("AB");
        if (streamed) {
            writer.startComponent().writeElementData("0007").endComponent();
        } else {
            writer.writeComponent("0007");
        }
        writer.writeEndSegment(); // Without ending the element

        assertEquals("S01*AB*0001*AB:0007~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    static void assertInvalid(EDIStreamValidationError expected, Executable write) {
        assertEquals(expected, assertThrows(EDIValidationException.class, write).getError());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testStreamedElementValidatedAfterFailedElement(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeElement("TOO-LONG"));
        writer.endElement(); // Not validated again

        writer.writeStartElement().writeElementData("1234567");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endElement);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testStreamedRepeatValidatedAfterFailedElement(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeElement("AB");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeElement("1234567"));
        writer.endElement();

        writer.writeRepeatElement().writeElementData("7654321");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endElement);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testStreamedComponentValidatedAfterFailedComponent(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001").writeStartElement();
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeComponent("TOO-LONG"));
        writer.endComponent();

        writer.startComponent().writeElementData("1234567");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endComponent);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testVersionedElementWrittenBeforeVersionReported(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = startX12("00501");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "200301", "1430", "1", "X", "005010");
        write(writer, "GE", "0", "1");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "2", "X", "005010");
        writer.flush();

        assertEquals(Arrays.asList("GS4 DATA_ELEMENT_TOO_SHORT 200301", "GS4 INVALID_DATE 200301"), errors);
        assertEquals("GS*FA*SENDER*RECEIVER*200301*1430*1*X*005010", stream.toString().split("~")[1]);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testVersionedElementWrittenBeforeVersionThrown(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        for (String value : new String[] { "FA", "SENDER", "RECEIVER", "200301", "1430", "1", "X", "005010" }) {
            writer.writeElement(value);
        }
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, thrown.getError());
        assertEquals("200301", thrown.getData().toString());
        assertEquals(4, thrown.getLocation().getElementPosition());
        writer.writeEndSegment(); // Reported once
    }

    EDIStreamWriter startX12(String version) throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaFactory.newFactory().getControlSchema(Standards.X12, new String[] { version }));
        writer.startInterchange();
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", version, "000000001", "0", "P", ":");
        return writer;
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testReleaseCharacterAppliedAfterISX(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = startX12("00704");
        write(writer, "ISX", "?");
        writer.writeStartSegment("GS");
        writer.writeElement("FA");
        if (streamed) {
            writer.writeStartElement().writeElementData("A*B?").endElement();
            writer.writeStartElement().writeElementData("xC~Dx".toCharArray(), 1, 4).endElement();
        } else {
            writer.writeElement("A*B?");
            writer.writeElement("xC~Dx".toCharArray(), 1, 4);
        }
        writer.flush();

        assertEquals(Character.valueOf('?'), writer.getDelimiters().get(EDIStreamConstants.Delimiters.RELEASE));
        assertEquals("GS*FA*A?*B??*C?~D", stream.toString().substring(stream.toString().indexOf("GS*")));
        assertEquals(Collections.emptyList(), errors);
    }

    @ParameterizedTest
    @CsvSource({
                 "true, true, true",
                 "true, true, false",
                 "true, false, true",
                 "true, false, false",
                 "false, false, true",
                 "false, false, false"
    })
    void testLargeElementWritten(boolean validated, boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        reportErrors();
        EDIStreamWriter writer = validated ? startX12("00501") : startWithoutSchema();
        if (validated) {
            String schema = TRANSACTION_SCHEMA.replace("maxLength=\"6\"", "maxLength=\"20000\"");
            writer.setTransactionSchema(SchemaFactory.newFactory()
                    .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8))));
        }
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        char[] text = new char[10000];
        Arrays.fill(text, 'A');
        writer.writeStartSegment("S01");
        if (streamed) {
            writer.writeStartElement().writeElementData(text, 0, 5000).writeElementData(text, 5000, 10000).endElement();
        } else {
            writer.writeElement(text, 0, 10000);
        }
        writer.writeEndSegment();

        assertEquals("S01*" + new String(text) + "~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    EDIStreamWriter startWithoutSchema() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00501", "000000001", "0", "P", ":");
        return writer;
    }

    @Test
    void testValuePaddedToLargeMinimum() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startX12("00501");
        String schema = TRANSACTION_SCHEMA.replace("minLength=\"5\" maxLength=\"6\"", "minLength=\"5000\" maxLength=\"6000\"");
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8))));
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        write(writer, "S01", "A");

        assertEquals("S01*".length() + 5000 + "~".length(), lastSegment(writer).length());
        assertEquals(Collections.emptyList(), errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testFailedStreamedElementEndedWithoutValidation(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeStartElement().writeElementData("TOO-LONG");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endElement);
        writer.endElement();
        writer.writeElement("0001");
        writer.writeEndSegment();
        assertEquals(format ? "S01**0001~" : "S01*TOO-LONG*0001~", lastSegment(writer));
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testFailedElementEndedBySegment(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        // The element is required, so validating the rejected value as empty is an error
        String schema = TRANSACTION_SCHEMA.replace("<element type=\"E001\"/>", "<element type=\"E001\" minOccurs=\"1\"/>");
        EDIStreamWriter writer = startX12("00501");
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8))));
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        writer.writeStartSegment("S01");
        if (streamed) {
            writer.writeStartElement().writeElementData("TOO-LONG");
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endElement);
        } else {
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeElement("TOO-LONG"));
        }
        writer.writeEndSegment();
        assertEquals(streamed && !format ? "S01*TOO-LONG~" : "S01*~", lastSegment(writer));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testFailedStreamedComponentEndedWithoutValidation(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        // Both components are required, so validating the rejected value as empty is an error
        String schema = STREAMED_SCHEMA.replace("<sequence><element type=\"E001\"/><element type=\"E002\"/></sequence>",
                "<sequence><element type=\"E001\" minOccurs=\"1\"/><element type=\"E002\" minOccurs=\"1\"/></sequence>");
        EDIStreamWriter writer = startX12("00501");
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(String.format(schema, "").getBytes(StandardCharsets.UTF_8))));
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001").writeStartElement();
        writer.startComponent().writeElementData("TOO-LONG");
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endComponent);
        writer.endComponent();
        writer.startComponent().writeElementData("0007").endComponent();
        writer.endElement();
        writer.writeEndSegment();
        assertEquals(format ? "S01*AB*0001*:0007~" : "S01*AB*0001*TOO-LONG:0007~", lastSegment(writer));
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testCompositeValidatedAfterFailedComponent(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        String schema = STREAMED_SCHEMA.replace("<element type=\"E002\"/></sequence>",
                "<element type=\"E002\" minOccurs=\"1\"/></sequence>");
        EDIStreamWriter writer = startX12("00501");
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(String.format(schema, "").getBytes(StandardCharsets.UTF_8))));
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001").writeStartElement();
        if (streamed) {
            writer.startComponent().writeElementData("TOO-LONG");
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, writer::endComponent);
        } else {
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeComponent("TOO-LONG"));
        }
        writer.endComponent();
        assertInvalid(EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING, writer::endElement);
    }

    @Test
    void testHeldTextFollowedByComponentValidatedOnce() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startTransaction("");
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001");
        writer.writeStartElement().writeElementData("");
        writer.writeComponent("AB").writeComponent("0007").endElement();
        writer.writeEndSegment();

        assertEquals("S01*AB*0001*AB:0007~", lastSegment(writer));
        assertEquals(Collections.emptyList(), errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testRejectedControlReferenceNotPublished(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        writer.writeElement("FA").writeElement("SENDER").writeElement("RECEIVER").writeElement("20200301").writeElement("1430");
        assertInvalid(EDIStreamValidationError.INVALID_CHARACTER_DATA, () -> writer.writeElement("BADREF"));

        assertNull(writer.getLocation().getControlReference(EDIType.Type.GROUP));
        assertEquals("000000001", writer.getLocation().getControlReference(EDIType.Type.INTERCHANGE));
    }

    @Test
    void testReportedControlReferencePublished() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startX12("00501");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "BADREF", "X", "005010");

        // The value is written when a reporter is used
        assertEquals("BADREF", writer.getLocation().getControlReference(EDIType.Type.GROUP));
        assertEquals(Collections.singletonList("GS6 INVALID_CHARACTER_DATA BADREF"), errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testRejectedVersionNotReportedForEarlierElement(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        for (String value : new String[] { "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X" }) {
            writer.writeElement(value);
        }
        assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeElement("0050101234567"));
        writer.endElement();
        writer.writeEndSegment(); // Error is not reported again for GS04
        writer.flush();
        assertEquals("GS*FA*SENDER*RECEIVER*20200301*1430*1*X*", stream.toString().split("~")[1]);
    }

    @Test
    void testInvalidVersionReportedOnce() throws Exception {
        reportErrors();
        EDIStreamWriter writer = startX12("00501");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "0050101234567");
        assertEquals(Collections.singletonList("GS8 DATA_ELEMENT_TOO_LONG 0050101234567"), errors);
    }

    @Test
    void testInvalidVersionReadReportedOnce() throws Exception {
        String input = "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *200301*1430*^*00501*000000001*0*P*:~"
                + "GS*FA*SENDER*RECEIVER*20200301*1430*1*X*0050101234567~GE*0*1~IEA*1*000000001~";
        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)))) {
            while (reader.hasNext()) {
                if (reader.next().isError()) {
                    errors.add(reader.getLocation().getSegmentTag() + reader.getLocation().getElementPosition() + " " + reader.getErrorType());
                }
            }
        }
        assertEquals(Collections.singletonList("GS8 DATA_ELEMENT_TOO_LONG"), errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testRejectedRepeatKeepsControlReference(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        writer.writeElement("FA").writeElement("SENDER").writeElement("RECEIVER").writeElement("20200301").writeElement("1430");
        writer.writeElement("1");
        writer.writeRepeatElement().writeElementData("BADREF");
        assertThrows(EDIValidationException.class, writer::endElement);

        assertEquals("1", writer.getLocation().getControlReference(EDIType.Type.GROUP));
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testReleaseCharacterAppliedWithoutSchema(boolean format, boolean streamed) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00704", "000000001", "0", "P", ":");
        writer.writeStartSegment("ISX");
        if (streamed) {
            writer.writeStartElement().writeElementData("?").endElement();
        } else {
            writer.writeElement("?");
        }
        writer.writeEndSegment();
        writer.writeStartSegment("GS");
        writer.writeElement("A*B?");
        writer.flush();

        assertEquals("ISX*?~GS*A?*B??", stream.toString().substring(106));
    }

    EDIStreamWriter startCompositeWithRequiredComponents() throws Exception {
        String schema = STREAMED_SCHEMA.replace("<element type=\"E002\"/></sequence>",
                "<element type=\"E002\" minOccurs=\"1\"/></sequence>");
        EDIStreamWriter writer = startX12("00501");
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(String.format(schema, "").getBytes(StandardCharsets.UTF_8))));
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        return writer;
    }

    @ParameterizedTest
    @CsvSource({ "true, true, true", "true, true, false", "true, false, true",
                 "false, true, true", "false, false, true" })
    void testCompositeValidatedWhenFailedComponentNotEnded(boolean format, boolean streamed, boolean ended) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = startCompositeWithRequiredComponents();
        writer.writeStartSegment("S01");
        writer.writeElement("AB").writeElement("0001").writeStartElement();
        if (!streamed) {
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, () -> writer.writeComponent("TOO-LONG"));
        } else {
            writer.startComponent().writeElementData("TOO-LONG");
            // The component may also be ended by the element
            assertInvalid(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, ended ? writer::endComponent : writer::endElement);
        }
        assertInvalid(EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING, writer::endElement);
    }

    @Test
    void testRejectedRepeatNotValidatedWithVersion() throws Exception {
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        writer.writeElement("FA").writeElement("SENDER").writeElement("RECEIVER").writeElement("20200301");
        writer.writeRepeatElement().writeElementData("200301");
        assertInvalid(EDIStreamValidationError.TOO_MANY_REPETITIONS, writer::endElement);
        writer.endElement();
        writer.writeElement("1430").writeElement("1").writeElement("X").writeElement("005010");
        writer.writeEndSegment(); // The rejected value was not written
        writer.flush();
        assertEquals("GS*FA*SENDER*RECEIVER*20200301^*1430*1*X*005010", stream.toString().split("~")[1]);
    }

    @Test
    void testAcceptedValueValidatedWithVersionAfterRejectedRepeat() throws Exception {
        EDIStreamWriter writer = startX12("00501");
        writer.writeStartSegment("GS");
        writer.writeElement("FA").writeElement("SENDER").writeElement("RECEIVER").writeElement("200301");
        writer.writeRepeatElement().writeElementData("20200301");
        assertInvalid(EDIStreamValidationError.TOO_MANY_REPETITIONS, writer::endElement);
        writer.endElement();
        writer.writeElement("1430").writeElement("1").writeElement("X").writeElement("005010");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals("200301", thrown.getData().toString()); // Written, so it is still validated
    }

    EDIStreamWriter startDateTime(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaFactory.newFactory().getControlSchema(Standards.EDIFACT, new String[] { "UNOA", "3" }));
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent("UNOA").writeComponent("3").endElement();
        writer.writeElement("SENDER").writeElement("RECEIVER");
        return writer.writeStartElement();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testComponentNotEndedValidatedByEndElement(boolean format) throws Exception {
        EDIStreamWriter writer = startDateTime(format);
        writer.writeComponent("200301").startComponent().writeElementData("ABCD");

        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endElement);
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, thrown.getError());
        assertEquals(4, thrown.getLocation().getElementPosition());
        assertEquals(2, thrown.getLocation().getComponentPosition());
        assertNull(thrown.getNextException());

        writer.endElement(); // The time is not validated again
        writer.writeElement("1").writeEndSegment();
        writer.flush();
        // Text is written before it is validated, unless it was held to be formatted
        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301:" + (format ? "" : "ABCD") + "+1'", stream.toString());
    }

    @ParameterizedTest
    @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
    void testEndElementRepeatedAfterMissingComponent(boolean format, boolean endComponent) throws Exception {
        EDIStreamWriter writer = startDateTime(format);
        writer.startComponent().writeElementData("200301");
        if (endComponent) {
            writer.endComponent();
        }

        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endElement);
        assertEquals(EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING, thrown.getError());
        assertNull(thrown.getNextException());

        writer.endElement(); // The date is not validated as the following component
        writer.writeElement("1").writeEndSegment();
        writer.flush();
        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301+1'", stream.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testValidComponentNotEnded(boolean format) throws Exception {
        reportErrors();
        EDIStreamWriter writer = startDateTime(format);
        writer.writeComponent("200301").startComponent().writeElementData("0930").endElement();
        writer.writeElement("1").writeEndSegment();
        writer.flush();
        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301:0930+1'", stream.toString());
        assertEquals(Collections.emptyList(), errors);
    }
}
