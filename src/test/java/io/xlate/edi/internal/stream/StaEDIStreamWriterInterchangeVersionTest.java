package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants.Delimiters;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;

/**
 * Tests starting an interchange with the standard and version of its control schema.
 */
class StaEDIStreamWriterInterchangeVersionTest {

    static final String MESSAGE_SCHEMA = "<schema xmlns=\"http://xlate.io/EDISchema/v4\">"
            + "<transaction><sequence><segment type=\"BGM\"/></sequence></transaction>"
            + "<elementType name=\"E001\" base=\"string\" maxLength=\"2\"/>"
            + "<segmentType name=\"BGM\"><sequence><element type=\"E001\"/></sequence></segmentType>"
            + "</schema>";

    EDIOutputFactory factory;
    List<String> errors;
    ByteArrayOutputStream stream;

    @BeforeEach
    void setup() {
        factory = EDIOutputFactory.newFactory();
        errors = new ArrayList<>();
        stream = new ByteArrayOutputStream();
    }

    void reportErrors() {
        factory.setErrorReporter((error, writer, location, data, typeReference) -> errors.add(
                location.getSegmentTag() + location.getElementPosition() + " " + error + " " + data));
    }

    static Schema controlSchema(String standard, String... version) throws Exception {
        return SchemaFactory.newFactory().getControlSchema(standard, version);
    }

    static void isa(EDIStreamWriter writer, String sender, String version) throws EDIStreamException {
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", sender, "ZZ", "RECEIVER       ",
              "200301", "1430", version.compareTo("00402") < 0 ? "U" : "^", version, "000000001", "0", "P", ":");
    }

    static void unb(EDIStreamWriter writer, String... syntax) throws EDIStreamException {
        write(writer, "UNB", syntax, "SENDER", "RECEIVER",
              new String[] { syntax[1].equals("4") ? "20200301" : "200301", "1430" }, "REF1");
    }

    static void message(EDIStreamWriter writer) throws EDIStreamException {
        write(writer, "UNH", "1", new String[] { "INVOIC", "D", "96A", "UN" });
        write(writer, "BGM", "380");
        write(writer, "UNT", "3", "1");
        write(writer, "UNZ", "1", "REF1");
        writer.endInterchange();
    }

    /** Verify the interchange can not be continued and nothing was written */
    void assertNothingWritten(EDIStreamWriter writer) throws EDIStreamException {
        assertThrows(Exception.class, writer::writeEndSegment);
        assertThrows(Exception.class, writer::writeEndSegment);
        writer.close();
        assertEquals("", stream.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = { "00200", "00401", "00402", "00501", "00704", "00801" })
    void testX12(String version) throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        assertSame(writer, writer.startInterchange(Standards.X12, version));
        assertSame(controlSchema(Standards.X12, version), writer.getControlSchema());
        isa(writer, "SENDER         ", version);
        write(writer, "IEA", "0", "000000002");
        writer.endInterchange();

        assertEquals(Collections.singletonList("IEA2 CONTROL_REFERENCE_MISMATCH 000000002"), errors);
    }

    @ParameterizedTest
    @CsvSource({
                 "UNOA:1, false",
                 "UNOA:3, false",
                 "UNOC:3, true",
                 "UNOA:4, false",
                 "UNOA:4, true",
                 "UNOA:4:::02, false",
                 "UNOA:4:::02, true",
    })
    void testEDIFACT(String syntax, boolean serviceAdvice) throws Exception {
        if (serviceAdvice) {
            factory.setProperty(Delimiters.DATA_ELEMENT, '+'); // Writer generates UNA
        }
        reportErrors();
        String[] version = syntax.split(":");
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.EDIFACT, version);
        assertSame(controlSchema(Standards.EDIFACT, version), writer.getControlSchema());
        unb(writer, version);
        message(writer);

        assertEquals(Collections.emptyList(), errors);
        assertEquals(serviceAdvice, stream.toString().startsWith("UNA"));
        assertTrue(stream.toString().contains("UNB+" + syntax + "+SENDER+"), stream::toString);
    }

    @Test
    void testTrailingEmptyComponentsIgnored() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.EDIFACT, "UNOA", "4", "", "", "");
        unb(writer, "UNOA", "4");
        message(writer);
        assertTrue(stream.toString().startsWith("UNB+UNOA:4+SENDER"), stream::toString);
    }

    @Test
    void testTRADACOMS() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.TRADACOMS, "ANA", "1");
        assertNotNull(writer.getControlSchema());
        write(writer, "STX", new String[] { "ANA", "1" }, new String[] { "5000000000000" }, new String[] { "5010000000000" },
              new String[] { "070315", "130233" }, "000007");
        write(writer, "END", "1");
        writer.endInterchange();

        assertEquals(Collections.singletonList("END1 CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT 1"), errors);
    }

    @ParameterizedTest
    @CsvSource({
                 "X12, 501",
                 "X12, 005010",
                 "X12, 0050X",
                 "X12, 00000",
                 "X12, ''",
                 "EDIFACT, UNOA",
                 "EDIFACT, UNOA:0",
                 "EDIFACT, UNOA:03",
                 "EDIFACT, UNOA:4:::2",
                 "TRADACOMS, ANA",
                 "x12, 00501",
                 "HL7, 2",
    })
    void testControlSchemaNotFound(String standard, String version) throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.startInterchange(standard, version.split(":")));
        assertTrue(thrown.getMessage().contains("Control schema not found"), thrown::getMessage);
        assertNull(writer.getControlSchema());
        writer.startInterchange(Standards.X12, "00501"); // The interchange was not started
    }

    @Test
    void testInterchangeAlreadyStarted() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        Schema schema = writer.getControlSchema();
        assertThrows(IllegalStateException.class, () -> writer.startInterchange(Standards.X12, "00200"));
        assertSame(schema, writer.getControlSchema());
    }

    @Test
    void testX12HeaderFormatted() throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        isa(writer, "SENDER", "00501");
        writer.flush();
        assertTrue(stream.toString().startsWith("ISA*00*          *00*          *ZZ*SENDER         *ZZ*"), stream::toString);
    }

    @Test
    void testHeaderErrorThrownByElement() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501").writeStartSegment("ISA");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, () -> writer.writeElement("??"));
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, thrown.getError());
    }

    @Test
    void testX12VersionDiffers() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> isa(writer, "SENDER         ", "00502"));
        assertTrue(thrown.getMessage().contains("started with version 00501, but header has version 00502"), thrown::getMessage);
        assertNothingWritten(writer);
    }

    /** The version is checked before the remaining elements are validated */
    @ParameterizedTest
    @CsvSource({
                 "UNOA:4, false, false",
                 "UNOA:4, true, false",
                 "UNOA:4, false, true",
                 "UNOA:4, true, true",
                 "UNOB:3, false, false",
                 "UNOB:3, true, false",
    })
    void testEDIFACTVersionDiffers(String written, boolean serviceAdvice, boolean reporter) throws Exception {
        if (serviceAdvice) {
            factory.setProperty(Delimiters.DATA_ELEMENT, '+');
        }
        if (reporter) {
            reportErrors(); // Not an error that can be reported
        }
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.EDIFACT, "UNOA", "3");
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> unb(writer, written.split(":")));
        assertTrue(thrown.getMessage().contains("started with version UNOA:3, but header has version " + written), thrown::getMessage);
        assertEquals(Collections.emptyList(), errors);
        assertNothingWritten(writer);
    }

    @Test
    void testStandardDiffers() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> writer.writeStartSegment("UNB"));
        assertTrue(thrown.getMessage().contains("started with standard X12, but header is EDIFACT"), thrown::getMessage);
        writer.flush();
        assertEquals("", stream.toString());

        // The header of the given standard may be written instead
        isa(writer, "SENDER         ", "00501");
        writer.flush();
        assertTrue(stream.toString().startsWith("ISA*"), stream::toString);
    }

    @Test
    void testVersionNotCheckedWhenSchemaProvided() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(controlSchema(Standards.X12, "00501"));
        writer.startInterchange();
        isa(writer, "SENDER         ", "00502");
        writer.flush();
        assertTrue(stream.toString().contains("*00502*"), stream::toString);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testSeveralInterchanges(boolean prettyPrint) throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, prettyPrint);
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(MESSAGE_SCHEMA.getBytes(StandardCharsets.UTF_8))));

        for (String version : Arrays.asList("3", "4", "4")) {
            errors.clear();
            writer.startInterchange(Standards.EDIFACT, "UNOA", version);
            assertSame(controlSchema(Standards.EDIFACT, "UNOA", version), writer.getControlSchema());
            unb(writer, "UNOA", version);
            message(writer);
            assertNull(writer.getControlSchema());
            // From the transaction schema only
            assertEquals(Collections.singletonList("BGM1 DATA_ELEMENT_TOO_LONG 380"), errors);
        }
    }

    static void isaGroupIea(EDIStreamWriter writer) throws EDIStreamException {
        isa(writer, "SENDER         ", "00501");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "997", "0001");
        write(writer, "AK1", "HC", "1");
        write(writer, "AK9", "A", "1", "1", "1");
        write(writer, "SE", "4", "0001");
        write(writer, "GE", "1", "1");
        write(writer, "IEA", "1", "000000001");
        writer.endInterchange();
    }

    /** Verify each interchange was written the same as the first */
    void assertRepeated(int count) {
        String output = stream.toString();
        assertEquals(0, output.length() % count, output);
        String first = output.substring(0, output.length() / count);
        assertEquals(String.join("", Collections.nCopies(count, first)), output);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testSeveralX12InterchangesSameSchema(boolean prettyPrint) throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, prettyPrint);
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        Schema schema = controlSchema(Standards.X12, "00501");
        writer.setControlSchema(schema);
        writer.startInterchange();
        isaGroupIea(writer);
        writer.startInterchange();
        assertThrows(IllegalStateException.class, writer::getStandard); // Not known until the header is written
        isaGroupIea(writer);
        writer.startInterchange();
        isaGroupIea(writer);

        assertSame(schema, writer.getControlSchema());
        assertEquals(Collections.emptyList(), errors);
        assertRepeated(3);
    }

    @ParameterizedTest
    @CsvSource({
                 "false, false",
                 "false, true",
                 "true, false",
                 "true, true",
    })
    void testSeveralEDIFACTInterchangesSameSchema(boolean prettyPrint, boolean serviceAdvice) throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, prettyPrint);
        if (serviceAdvice) {
            factory.setProperty(Delimiters.DATA_ELEMENT, '+');
        }
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(controlSchema(Standards.EDIFACT, "UNOA", "4"));

        for (int i = 0; i < 3; i++) {
            writer.startInterchange();
            unb(writer, "UNOA", "4");
            message(writer);
        }

        assertEquals(Collections.emptyList(), errors);
        assertRepeated(3);
    }

    @Test
    void testSeveralInterchangesWithoutSchema() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        isaGroupIea(writer);
        writer.startInterchange();
        isaGroupIea(writer);
        assertRepeated(2);
    }

    @Test
    void testSeveralInterchangesOfDifferentStandards() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);
        writer.startInterchange(Standards.EDIFACT, "UNOA", "3");
        unb(writer, "UNOA", "3");
        // Delimiters of the X12 interchange are data here
        write(writer, "UNH", "1*~^", new String[] { "INVOIC", "D", "96A", "UN" });
        write(writer, "UNT", "2", "1*~^");
        write(writer, "UNZ", "1", "REF1");
        writer.endInterchange();
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);

        assertEquals(Collections.emptyList(), errors);
        assertTrue(stream.toString().contains("~UNB+UNOA:3+"), stream::toString);
        assertTrue(stream.toString().contains("'UNH+1*~^+INVOIC:D:96A:UN'"), stream::toString);
        assertTrue(stream.toString().contains("'ISA*00*"), stream::toString);
    }

    @Test
    void testControlErrorsReportedInLaterInterchange() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);
        writer.startInterchange(Standards.X12, "00501");
        isa(writer, "SENDER         ", "00501");
        write(writer, "IEA", "1", "000000002");
        writer.endInterchange();

        assertEquals(Arrays.asList("IEA1 CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT 1",
                                   "IEA2 CONTROL_REFERENCE_MISMATCH 000000002"),
                     errors);
    }

    @Test
    void testVersionCheckedInLaterInterchange() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);
        writer.startInterchange(Standards.X12, "00501");
        String before = stream.toString();
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> isa(writer, "SENDER         ", "00502"));
        assertTrue(thrown.getMessage().contains("started with version 00501, but header has version 00502"), thrown::getMessage);
        writer.flush();
        assertEquals(before, stream.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testVersionGivenForOneInterchangeOnly(boolean schemaSet) throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        if (schemaSet) {
            writer.setControlSchema(controlSchema(Standards.EDIFACT, "UNOA", "3")); // Replaced, and not restored
        }
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);
        assertNull(writer.getControlSchema());

        writer.startInterchange();
        isa(writer, "SENDER         ", "00502");
        write(writer, "IEA", "1", "000000002");
        writer.endInterchange();
        assertEquals(Collections.emptyList(), errors);
        assertTrue(stream.toString().contains("*00502*"), stream::toString);
    }

    @Test
    void testVersionNotCheckedAfterSchemaReplaced() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        isaGroupIea(writer);
        writer.setControlSchema(controlSchema(Standards.X12, "00501"));
        writer.startInterchange();
        isa(writer, "SENDER         ", "00502");
        writer.flush();
        assertTrue(stream.toString().contains("*00502*"), stream::toString);
    }

    static Schema transactionSchema() throws Exception {
        return SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(MESSAGE_SCHEMA.getBytes(StandardCharsets.UTF_8)));
    }

    static void isaBgmIea(EDIStreamWriter writer) throws EDIStreamException {
        isa(writer, "SENDER         ", "00501");
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "997", "0001");
        write(writer, "BGM", "38");
        write(writer, "SE", "3", "0001");
        write(writer, "GE", "1", "1");
        write(writer, "IEA", "1", "000000001");
        writer.endInterchange();
    }

    @Test
    void testTransactionSchemaUsedAfterControlSchemaReplaced() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(controlSchema(Standards.EDIFACT, "UNOA", "3"));
        writer.setTransactionSchema(transactionSchema());
        writer.startInterchange();
        unb(writer, "UNOA", "3");
        message(writer);
        assertEquals(Collections.singletonList("BGM1 DATA_ELEMENT_TOO_LONG 380"), errors);
        errors.clear();

        writer.setControlSchema(controlSchema(Standards.X12, "00501"));
        writer.startInterchange();
        isaBgmIea(writer);
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testTransactionSchemaSetBeforeControlSchema() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setTransactionSchema(transactionSchema());
        writer.setControlSchema(controlSchema(Standards.X12, "00501"));
        writer.startInterchange();
        isaBgmIea(writer);
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testControlValuesClearedWhenSchemaRemoved() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(controlSchema(Standards.X12, "00501"));
        writer.startInterchange();
        isaGroupIea(writer);
        assertEquals("000000001", writer.getLocation().getControlReference());

        writer.setControlSchema(null);
        writer.startInterchange();
        isa(writer, "SENDER         ", "00501");
        assertNull(writer.getLocation().getControlReference());
        assertEquals(-1, writer.getLocation().getControlCount());
    }

    @Test
    void testInterchangeNotStartedAfterMissingTrailer() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        isa(writer, "SENDER         ", "00501");
        writer.endInterchange();
        assertThrows(IllegalStateException.class, writer::startInterchange);
        assertThrows(IllegalStateException.class, () -> writer.startInterchange(Standards.X12, "00501"));
    }
}
