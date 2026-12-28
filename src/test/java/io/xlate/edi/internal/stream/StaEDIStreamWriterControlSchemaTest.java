package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * Tests the selection of a bundled control schema by the writer. Most compare the
 * result to that of a writer given the same schema prior to the interchange.
 */
class StaEDIStreamWriterControlSchemaTest {

    static final String TRANSACTION_SCHEMA = "<schema xmlns=\"http://xlate.io/EDISchema/v4\">"
            + "<transaction><sequence><segment type=\"S01\"/></sequence></transaction>"
            + "<elementType name=\"E001\" base=\"string\" maxLength=\"3\"/>"
            + "<segmentType name=\"S01\"><sequence><element type=\"E001\"/></sequence></segmentType>"
            + "</schema>";

    interface Content {
        void write(EDIStreamWriter writer) throws EDIStreamException;
    }

    EDIOutputFactory factory;
    List<String> errors;
    ByteArrayOutputStream stream;

    @BeforeEach
    void setup() {
        factory = EDIOutputFactory.newFactory();
        errors = new ArrayList<>();
    }

    void reportErrors() {
        factory.setErrorReporter((error, writer, location, data, typeReference) -> errors.add(
                String.join("|",
                            error.toString(),
                            location.toString(),
                            String.valueOf(data),
                            typeReference == null ? "" : typeReference.getReferencedType().getId())));
    }

    EDIStreamWriter newWriter(boolean validateControls) {
        factory.setProperty(EDIOutputFactory.EDI_VALIDATE_CONTROL_STRUCTURE, validateControls);
        stream = new ByteArrayOutputStream();
        return factory.createEDIStreamWriter(stream);
    }

    static Schema controlSchema(String standard, String... version) throws Exception {
        return SchemaFactory.newFactory().getControlSchema(standard, version);
    }

    static Schema transactionSchema() throws Exception {
        return SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(TRANSACTION_SCHEMA.getBytes(StandardCharsets.UTF_8)));
    }

    /** The document code written by {@link #edifact} is longer than this schema allows */
    static Schema messageSchema() throws Exception {
        String schema = TRANSACTION_SCHEMA.replace("S01", "BGM").replace("maxLength=\"3\"", "maxLength=\"2\"");
        return SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Write the content using both a provided and a selected schema, verify the output and
     * errors are the same, and return the errors.
     */
    List<String> assertSameAsProvided(Schema expected, Content content) throws Exception {
        assertNotNull(expected);
        reportErrors();

        EDIStreamWriter writer = newWriter(false);
        writer.setControlSchema(expected);
        content.write(writer);
        writer.close();
        List<String> expectedErrors = new ArrayList<>(errors);
        String expectedOutput = stream.toString();
        errors.clear();

        writer = newWriter(true);
        assertNull(writer.getControlSchema());
        content.write(writer);
        writer.close();
        assertSame(expected, writer.getControlSchema());
        assertEquals(expectedErrors, errors);
        assertEquals(expectedOutput, stream.toString());

        return errors;
    }

    static void assertErrorTypes(List<String> errors, EDIStreamValidationError... types) {
        assertEquals(Arrays.asList(types).toString(),
                     Arrays.toString(errors.stream().map(e -> e.substring(0, e.indexOf('|'))).toArray()));
    }

    static void isa(EDIStreamWriter writer, String version, String senderQualifier) throws EDIStreamException {
        write(writer, "ISA", "00", "          ", "00", "          ", senderQualifier, "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", version, "000000001", "0", "P", ":");
    }

    static void x12(EDIStreamWriter writer, String version, String senderQualifier, String trailerReference) throws EDIStreamException {
        writer.startInterchange();
        isa(writer, version, senderQualifier);
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "000", "0001");
        write(writer, "S01", "ABCD");
        write(writer, "SE", "3", "0001");
        write(writer, "GE", "1", "1");
        write(writer, "IEA", "1", trailerReference);
        writer.endInterchange();
    }

    static void edifact(EDIStreamWriter writer, boolean una, String[] syntax, Object sender, String trailerReference) throws EDIStreamException {
        writer.startInterchange();
        if (una) {
            writer.writeStartSegment("UNA").writeEndSegment();
        }
        write(writer, "UNB", syntax, sender, new String[] { "RECEIVER", "14" }, new String[] { syntax[1].equals("4") ? "20200301" : "200301", "1430" }, "REF1");
        write(writer, "UNH", "1", new String[] { "INVOIC", "D", "96A", "UN" });
        write(writer, "BGM", "380");
        write(writer, "UNT", "3", "1");
        write(writer, "UNZ", "1", trailerReference);
        writer.endInterchange();
    }

    static void tradacoms(EDIStreamWriter writer, String time, String messageCount) throws EDIStreamException {
        writer.startInterchange();
        write(writer, "STX", new String[] { "ANA", "1" }, new String[] { "5000000000000", "SOME STORES LTD" },
              new String[] { "5010000000000", "SUPPLIER UK LTD" }, new String[] { "070315", time }, "000007", "PASSW", "ORDHDR", "B");
        write(writer, "MHD", "1", new String[] { "ORDHDR", "9" });
        write(writer, "TYP", "0430", "NEW-ORDERS");
        write(writer, "MTR", "3");
        write(writer, "END", messageCount);
        writer.endInterchange();
    }

    @ParameterizedTest
    @ValueSource(strings = { "00200", "00401", "00402", "00501", "00704", "00801" })
    void testX12(String version) throws Exception {
        Schema expected = controlSchema(Standards.X12, version);

        // The repetition separator is not a valid value of ISA11 prior to 00402
        List<String> valid = assertSameAsProvided(expected, w -> x12(w, version, "ZZ", "000000001"));
        assertEquals(version.compareTo("00402") < 0 ? 1 : 0, valid.size(), valid::toString);
        errors.clear();

        List<String> invalid = assertSameAsProvided(expected, w -> x12(w, version, "??", "000000002"));
        assertTrue(invalid.get(0).startsWith("INVALID_CODE_VALUE|"), invalid::toString);
        assertTrue(invalid.get(invalid.size() - 1).startsWith("CONTROL_REFERENCE_MISMATCH|"), invalid::toString);
    }

    @ParameterizedTest
    @CsvSource({
                 "3, false, false",
                 "3, true, false",
                 "3, false, true",
                 "4, false, false",
                 "4, true, false",
                 "4, false, true",
    })
    void testEDIFACT(String version, boolean una, boolean delimitersSpecified) throws Exception {
        if (delimitersSpecified) {
            factory.setProperty(Delimiters.DATA_ELEMENT, '|'); // Writer generates UNA
        }

        String[] syntax = { "UNOA", version };
        Schema expected = controlSchema(Standards.EDIFACT, syntax);
        String[] sender = { "SENDER", "14" };

        assertErrorTypes(assertSameAsProvided(expected, w -> edifact(w, una, syntax, sender, "REF1")));
        assertEquals(una || delimitersSpecified, stream.toString().startsWith("UNA"));
        assertErrorTypes(assertSameAsProvided(expected, w -> edifact(w, una, syntax, "", "REF2")),
                         EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING,
                         EDIStreamValidationError.CONTROL_REFERENCE_MISMATCH);
    }

    @ParameterizedTest
    @ValueSource(strings = { "01", "02" })
    void testEDIFACTRelease(String release) throws Exception {
        String[] syntax = { "UNOA", "4", "", "", release };
        Schema expected = controlSchema(Standards.EDIFACT, syntax);

        assertErrorTypes(assertSameAsProvided(expected, w -> edifact(w, false, syntax, new String[] { "SENDER", "14" }, "REF1")));
    }

    @Test
    void testEDIFACTTooManyComponentsAndRepetitions() throws Exception {
        String[] syntax = { "UNOA", "4" };

        List<String> actual = assertSameAsProvided(controlSchema(Standards.EDIFACT, syntax), writer -> {
            writer.startInterchange();
            writer.writeStartSegment("UNB");
            writer.writeStartElement().writeComponent("UNOA").writeComponent("4").endElement();
            writer.writeStartElement().writeComponent("A").writeComponent("14").writeComponent("C").writeComponent("D").writeComponent("E").endElement();
            writer.writeStartElement();
            writer.startComponent().writeElementData("RECEIVER").endComponent();
            writer.endElement();
            writer.writeRepeatElement();
            writer.startComponent().writeElementData("AGAIN").endComponent();
            writer.endElement();
            writer.writeStartElement().writeComponent("20200301").writeEmptyComponent().endElement();
            writer.writeStartElement().writeElementData("REF1").endElement();
            writer.writeEndSegment();
        });

        assertErrorTypes(actual,
                         EDIStreamValidationError.TOO_MANY_COMPONENTS,
                         EDIStreamValidationError.TOO_MANY_REPETITIONS,
                         EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING);
    }

    @Test
    void testTRADACOMS() throws Exception {
        Schema expected = controlSchema(Standards.TRADACOMS, "ANA", "1");

        assertErrorTypes(assertSameAsProvided(expected, w -> tradacoms(w, "130233", "1")));
        assertErrorTypes(assertSameAsProvided(expected, w -> tradacoms(w, "ABCDEF", "2")),
                         EDIStreamValidationError.INVALID_TIME,
                         EDIStreamValidationError.CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT);
    }

    @Test
    void testDisabledByDefault() throws Exception {
        reportErrors();
        EDIStreamWriter writer = factory.createEDIStreamWriter(new ByteArrayOutputStream());
        x12(writer, "00501", "??", "000000002");
        assertNull(writer.getControlSchema());
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testProvidedSchemaNotReplaced() throws Exception {
        Schema provided = controlSchema(Standards.X12, "00200");
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        writer.setControlSchema(provided);
        x12(writer, "00501", "ZZ", "000000001");
        assertSame(provided, writer.getControlSchema());
    }

    @Test
    void testNoSchemaForVersion() throws Exception {
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        x12(writer, "00100", "??", "000000002");
        assertNull(writer.getControlSchema());
        assertEquals(Collections.emptyList(), errors);
        assertTrue(stream.toString().endsWith("IEA*1*000000002~"));
    }

    @Test
    void testMissingEDIFACTVersionRejectedByDialect() throws Exception {
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("UNB").writeElement("UNOA");
        EDIStreamException thrown = assertThrows(EDIStreamException.class, writer::writeEndSegment);
        assertTrue(thrown.getMessage().contains("Unable to obtain version"), thrown::getMessage);
        assertNull(writer.getControlSchema());
    }

    @Test
    void testErrorsBeforeVersionThrownAtEndOfSegment() throws Exception {
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        for (String value : new String[] { "??", "          ", "00", "          ", "??", "SENDER         ", "ZZ", "RECEIVER       ",
                                           "200301", "1430", "^", "00501", "000000001", "0", "P", ":" }) {
            writer.writeElement(value);
        }

        EDIValidationException first = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, first.getError());
        assertEquals(1, first.getLocation().getElementPosition());
        EDIValidationException second = first.getNextException();
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, second.getError());
        assertEquals(5, second.getLocation().getElementPosition());
        assertNull(second.getNextException());

        // The client may continue after handling the exception
        writer.writeEndSegment();
        write(writer, "IEA", "0", "000000001");
        writer.endInterchange();
        assertTrue(stream.toString().endsWith("*P*:~IEA*0*000000001~"), stream::toString);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testTransactionSchema(boolean setBeforeInterchange) throws Exception {
        Schema transaction = transactionSchema();

        List<String> actual = assertSameAsProvided(controlSchema(Standards.X12, "00501"), writer -> {
            if (setBeforeInterchange) {
                writer.setTransactionSchema(transaction);
                x12(writer, "00501", "ZZ", "000000001");
            } else {
                writer.startInterchange();
                isa(writer, "00501", "ZZ");
                write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
                writer.setTransactionSchema(transaction);
                write(writer, "ST", "000", "0001");
                write(writer, "S01", "ABCD");
                write(writer, "SE", "3", "0001");
                write(writer, "GE", "1", "1");
                write(writer, "IEA", "1", "000000001");
                writer.endInterchange();
            }
        });

        assertErrorTypes(actual, EDIStreamValidationError.DATA_ELEMENT_TOO_LONG);
    }

    @Test
    void testFormatElementsAppliedAfterHeader() throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        isa(writer, "00501", "ZZ");
        write(writer, "IEA", "0", "1");
        writer.endInterchange();
        assertTrue(stream.toString().endsWith("IEA*0*000000001~"), stream::toString);
        assertFalse(stream.toString().contains("null"));
    }

    static void unbWithShortTime(EDIStreamWriter writer, String syntaxId) throws EDIStreamException {
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent(syntaxId).writeComponent("3").endElement();
        writer.writeElement("SENDER").writeElement("RECEIVER");
        writer.writeStartElement().writeComponent("200301").writeComponent("930").endElement();
        writer.writeElement("1");
        writer.writeEndSegment();
        writer.flush();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testEDIFACTHeaderFormattedAfterVersion(boolean una) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        if (una) {
            factory.setProperty(Delimiters.DATA_ELEMENT, '+'); // Writer generates UNA
        }

        assertErrorTypes(assertSameAsProvided(controlSchema(Standards.EDIFACT, "UNOA", "3"), w -> unbWithShortTime(w, "UNOA")));
        assertEquals(una, stream.toString().startsWith("UNA"));
        assertTrue(stream.toString().endsWith("UNB+UNOA:3+SENDER+RECEIVER+200301:0930+1'"), stream::toString);
    }

    @Test
    void testX12HeaderFormattedAfterVersion() throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);

        assertErrorTypes(assertSameAsProvided(controlSchema(Standards.X12, "00501"), writer -> {
            writer.startInterchange();
            writer.writeStartSegment("ISA");
            for (String value : new String[] { "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
                                               "200301", "1430", "^", "00501" }) {
                writer.writeElement(value);
            }
            writer.writeStartElement().writeElementData("1").endElement(); // Held until complete
            writer.writeElement("0").writeElement("P").writeElement(":").writeEndSegment();
            write(writer, "IEA", "0", "1");
            writer.endInterchange();
        }));
        assertTrue(stream.toString().endsWith("*00501*000000001*0*P*:~IEA*0*000000001~"), stream::toString);
    }

    @Test
    void testX12HeaderElementBeforeVersionNotFormatted() throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        for (String value : new String[] { "00", "          ", "00", "          ", "ZZ", "SENDER", "ZZ", "RECEIVER       ",
                                           "200301", "1430", "^", "00501", "000000001", "0", "P", ":" }) {
            writer.writeElement(value);
        }

        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, thrown.getError());
        assertEquals(6, thrown.getLocation().getElementPosition());
        // The short sender moves the delimiters from their fixed positions
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
    }

    @Test
    void testHeaderErrorAfterVersionThrownByElement() throws Exception {
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        // Not a valid syntax identifier, thrown when the segment ends
        writer.writeStartElement().writeComponent("XXXX").writeComponent("3").endElement();
        assertNotNull(writer.getControlSchema());
        writer.writeElement("SENDER").writeElement("RECEIVER");
        writer.writeStartElement().writeComponent("200301");

        EDIValidationException time = assertThrows(EDIValidationException.class, () -> writer.writeComponent("930"));
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, time.getError());
        assertEquals(4, time.getLocation().getElementPosition());
        assertEquals(2, time.getLocation().getComponentPosition());
        writer.endComponent().endElement();
    }

    @Test
    void testVersionElementErrorThrownAtEndOfSegment() throws Exception {
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent("XXXX").writeComponent("3").endElement();
        writer.writeElement("SENDER").writeElement("RECEIVER");
        writer.writeStartElement().writeComponent("200301").writeComponent("0930").endElement();
        writer.writeElement("1");

        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, thrown.getError());
        assertEquals(1, thrown.getLocation().getElementPosition());
        assertEquals(1, thrown.getLocation().getComponentPosition());
        assertNull(thrown.getNextException());

        writer.writeEndSegment();
        writer.flush();
        assertEquals("UNB+XXXX:3+SENDER+RECEIVER+200301:0930+1'", stream.toString());
    }

    @Test
    void testSchemaSelectedForEachInterchange() throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true); // Allows for another interchange
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        String[] sender = { "SENDER", "14" };

        for (String version : new String[] { "3", "4", "4" }) {
            String[] syntax = { "UNOA", version };
            edifact(writer, false, syntax, sender, "REF1");
            assertSame(controlSchema(Standards.EDIFACT, syntax), writer.getControlSchema());
        }

        assertErrorTypes(errors);

        // A provided schema replaces the one selected for the previous interchange
        Schema provided = controlSchema(Standards.EDIFACT, "UNOA", "3");
        writer.setControlSchema(provided);
        edifact(writer, false, new String[] { "UNOA", "3" }, sender, "REF1");
        assertSame(provided, writer.getControlSchema());
        assertErrorTypes(errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testVersionComponentNotEnded(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);

        List<String> actual = assertSameAsProvided(controlSchema(Standards.EDIFACT, "UNOA", "3"), writer -> {
            writer.startInterchange();
            writer.writeStartSegment("UNB");
            writer.writeStartElement().writeComponent("UNOA").startComponent().writeElementData("3").endElement();
            writer.writeElement("SENDER").writeElement("RECEIVER");
            writer.writeStartElement().writeComponent("200301").startComponent().writeElementData("ABCD").endElement();
            writer.writeElement("1").writeEndSegment();
        });
        assertErrorTypes(actual, EDIStreamValidationError.INVALID_CHARACTER_DATA);
    }

    @Test
    void testVersionElementRepeated() throws Exception {
        List<String> actual = assertSameAsProvided(controlSchema(Standards.EDIFACT, "UNOA", "4"), writer -> {
            writer.startInterchange();
            writer.writeStartSegment("UNB");
            writer.writeStartElement().writeComponent("UNOA").writeComponent("4");
            // The version is that of the first occurrence
            writer.writeRepeatElement().writeComponent("UNOA").writeComponent("3").endElement();
            writer.writeElement("SENDER").writeElement("RECEIVER");
            writer.writeStartElement().writeComponent("20200301").writeComponent("0930").endElement();
            writer.writeElement("1").writeEndSegment();
        });

        assertErrorTypes(actual, EDIStreamValidationError.TOO_MANY_REPETITIONS);
        assertTrue(stream.toString().startsWith("UNB+UNOA:4*UNOA:3+SENDER"), stream::toString);
    }

    @Test
    void testRepeatedElementBeforeVersion() throws Exception {
        EDIStreamWriter writer = newWriter(true);
        writer.startInterchange();
        writer.writeStartSegment("ISA").writeElement("00");
        writer.writeStartElement().writeElementData("          ").endElement();
        writer.writeRepeatElement().writeElementData("          ").endElement();
        for (String value : new String[] { "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
                                           "200301", "1430", "^", "00501" }) {
            writer.writeElement(value);
        }

        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        assertEquals(EDIStreamValidationError.TOO_MANY_REPETITIONS, thrown.getError());
        assertEquals(2, thrown.getLocation().getElementPosition());
        assertEquals(2, thrown.getLocation().getElementOccurrence());
        assertNull(thrown.getNextException());
    }

    @Test
    void testSegmentEndedWithVersionElementOpen() throws Exception {
        List<String> actual = assertSameAsProvided(controlSchema(Standards.EDIFACT, "UNOA", "3"), writer -> {
            writer.startInterchange();
            writer.writeStartSegment("UNB");
            writer.writeStartElement().writeComponent("XXXX").startComponent().writeElementData("3");
            writer.writeEndSegment();
        });

        assertEquals("UNB+XXXX:3'", stream.toString());
        assertTrue(actual.get(0).startsWith("INVALID_CODE_VALUE|"), actual::toString);
        assertTrue(actual.get(1).startsWith("REQUIRED_DATA_ELEMENT_MISSING|"), actual::toString);
    }

    @Test
    void testSelectedSchemaNotRetainedWhenNextVersionUnknown() throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        writer.setTransactionSchema(messageSchema());
        edifact(writer, false, new String[] { "UNOA", "3" }, "SENDER", "REF1");
        assertSame(controlSchema(Standards.EDIFACT, "UNOA", "3"), writer.getControlSchema());
        assertErrorTypes(errors, EDIStreamValidationError.DATA_ELEMENT_TOO_LONG);
        errors.clear();

        // The missing sender, message content, and trailer reference are not validated without a control schema
        edifact(writer, false, new String[] { "UNOA", "0" }, "", "REF2");
        assertNull(writer.getControlSchema());
        assertErrorTypes(errors);
    }

    @Test
    void testTransactionSchemaRetainedForEachInterchange() throws Exception {
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        reportErrors();
        EDIStreamWriter writer = newWriter(true);
        writer.setTransactionSchema(messageSchema());

        for (String version : new String[] { "3", "4" }) {
            String[] syntax = { "UNOA", version };
            errors.clear();
            edifact(writer, false, syntax, "SENDER", "REF1");
            assertSame(controlSchema(Standards.EDIFACT, syntax), writer.getControlSchema());
            assertErrorTypes(errors, EDIStreamValidationError.DATA_ELEMENT_TOO_LONG);
        }
    }

    static EDIStreamWriter unbBeforeDateTime(EDIStreamWriter writer) throws EDIStreamException {
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent("UNOA").writeComponent("3").endElement();
        return writer.writeElement("SENDER").writeElement("RECEIVER");
    }

    @ParameterizedTest
    @CsvSource({ "true, false", "false, false", "true, true", "false, true" })
    void testEndElementRetriedAfterMissingComponent(boolean endComponent, boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = unbBeforeDateTime(newWriter(true));
        writer.writeStartElement().startComponent().writeElementData("200301");
        if (endComponent) {
            writer.endComponent();
        }

        EDIValidationException missing = assertThrows(EDIValidationException.class, writer::endElement);
        assertEquals(EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING, missing.getError());
        assertNull(missing.getNextException());

        writer.endElement(); // The date is not validated again
        writer.writeElement("1").writeEndSegment();
        writer.flush();
        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301+1'", stream.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testEndElementRetriedAfterInvalidComponentNotEnded(boolean format) throws Exception {
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        EDIStreamWriter writer = unbBeforeDateTime(newWriter(true));
        writer.writeStartElement().writeComponent("200301").startComponent().writeElementData("ABCD");

        EDIValidationException invalid = assertThrows(EDIValidationException.class, writer::endElement);
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, invalid.getError());

        writer.endElement();
        writer.writeElement("1").writeEndSegment();
        writer.flush();
        // Text is written before it is validated, unless it was held to be formatted
        assertEquals("UNB+UNOA:3+SENDER+RECEIVER+200301:" + (format ? "" : "ABCD") + "+1'", stream.toString());
    }
}
