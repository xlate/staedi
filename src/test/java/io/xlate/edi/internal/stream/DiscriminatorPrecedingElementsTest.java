package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamReader;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;

/**
 * Tests validation of the elements received before the discriminator that selects the
 * implementation of a segment or loop.
 */
class DiscriminatorPrecedingElementsTest {

    static final String TYPES = ""
            + "<elementType name='E1' base='string' minLength='2' maxLength='3'/>"
            + "<elementType name='E2' base='identifier' maxLength='1'/>"
            + "<elementType name='E3' base='identifier' maxLength='2'/>"
            + "<elementType name='E4' base='identifier' maxLength='2'><version minVersion='D.96A' maxLength='1'/></elementType>"
            + "<compositeType name='C1'><sequence><element type='E3'/><element type='E2'/></sequence></compositeType>"
            + "<segmentType name='BHT'><sequence><element type='E1'/></sequence></segmentType>"
            + "<segmentType name='NM1'><sequence>"
            + "<element type='E1' maxOccurs='3'/><element type='E3'/><composite type='C1' maxOccurs='3'/><element type='E2'/><element type='E1'/>"
            + "</sequence></segmentType>";

    static final String ANY = "<element position='%d'/>";
    static final String CODE = "<element position='%d'><enumeration><value>%s</value></enumeration></element>";

    static final String ANY_REPEATED = "<element position='1' maxOccurs='3'/>";

    List<String> errors = new ArrayList<>();
    /** Location and text of each NM1 element read */
    List<String> values = new ArrayList<>();

    static String code(int position, String value) {
        return String.format(CODE, position, value);
    }

    static String any(int position) {
        return String.format(ANY, position);
    }

    /** NM1 implemented as a segment, selected using NM104 */
    static String segment(String code, String... elements) {
        return "<segment type='NM1' code='NM1" + code + "' discriminator='4' maxOccurs='3'><sequence>"
                + String.join("", elements) + code(4, code) + "<element position='5' minOccurs='1'/></sequence></segment>";
    }

    /** NM1 that is the start of a loop, selected using NM104 */
    static String loop(String code, String... elements) {
        return "<loop type='L1' code='L1" + code + "' discriminator='4' maxOccurs='3'><sequence><segment type='NM1'><sequence>"
                + String.join("", elements) + code(4, code) + any(5) + "</sequence></segment></sequence></loop>";
    }

    static Schema schema(String xml) throws Exception {
        return SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(("<schema xmlns='http://xlate.io/EDISchema/v4'>" + xml + TYPES + "</schema>")
                        .getBytes(StandardCharsets.UTF_8)));
    }

    static Schema segments(String... implementations) throws Exception {
        return schema("<transaction><sequence><segment type='BHT'/><segment type='NM1' maxOccurs='5'/></sequence></transaction>"
                + "<implementation><sequence><segment type='BHT'/>" + String.join("", implementations) + "</sequence></implementation>");
    }

    static Schema loops(String... implementations) throws Exception {
        return schema("<transaction><sequence><segment type='BHT'/>"
                + "<loop code='L1' maxOccurs='5'><sequence><segment type='NM1'/></sequence></loop></sequence></transaction>"
                + "<implementation><sequence><segment type='BHT'/>" + String.join("", implementations) + "</sequence></implementation>");
    }

    static Schema standardImplementation(boolean loop) throws Exception {
        return loop ? loops(loop("A", any(1)), loop("B", any(1))) : segments(segment("A", any(1)), segment("B", any(1)));
    }

    List<String> read(Schema schema, String segments) throws Exception {
        int count = segments.length() - segments.replace("~", "").length() + 2;
        String edi = "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *200301*1430*^*00501*000000001*0*P*:~"
                + "GS*FA*S1*R1*20200301*1430*1*X*005010~ST*997*0001~" + segments
                + "SE*" + count + "*0001~GE*1*1~IEA*1*000000001~";
        return read(schema, edi.getBytes(StandardCharsets.UTF_8), "");
    }

    /** Read the interchange, collecting the errors of segments with the given prefix */
    List<String> read(Schema schema, byte[] edi, String segmentPrefix) throws Exception {
        try (EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(new ByteArrayInputStream(edi))) {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    reader.setTransactionSchema(schema);
                } else if (event.isError() && reader.getLocation().getSegmentTag().startsWith(segmentPrefix)) {
                    addError(reader.getErrorType(), reader.getLocation());
                } else if (event == EDIStreamEvent.ELEMENT_DATA && "NM1".equals(reader.getLocation().getSegmentTag())) {
                    addValue(reader.getText(), reader.getLocation());
                }
            }
        }

        return errors;
    }

    void addValue(String text, io.xlate.edi.stream.Location location) {
        String component = location.getComponentPosition() > 0 ? "-" + location.getComponentPosition() : "";
        values.add(location.getElementPosition() + "." + location.getElementOccurrence() + component + "=" + text);
    }

    void addError(EDIStreamValidationError error, io.xlate.edi.stream.Location location) {
        String position = location.getSegmentTag();
        if (location.getElementPosition() > 0) {
            position += location.getElementPosition();
        }
        if (location.getComponentPosition() > 0) {
            position += "-" + location.getComponentPosition();
        }
        errors.add(position + " " + error);
    }

    EDIStreamWriter writer(Schema schema, ByteArrayOutputStream stream, boolean format, boolean reporter) throws Exception {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, format);
        if (reporter) {
            factory.setErrorReporter((error, writer, location, data, type) -> addError(error, location));
        }
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.X12, "00501");
        writer.setTransactionSchema(schema);
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00501", "000000001", "0", "P", ":");
        write(writer, "GS", "FA", "S1", "R1", "20200301", "1430", "1", "X", "005010");
        write(writer, "ST", "997", "0001");
        write(writer, "BHT", "XX");
        return writer;
    }

    static String nm1(ByteArrayOutputStream stream) {
        return stream.toString().substring(stream.toString().indexOf("NM1"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testStandardErrorsRead(boolean loop) throws Exception {
        assertEquals(Arrays.asList("NM11 DATA_ELEMENT_TOO_LONG", "NM15 DATA_ELEMENT_TOO_SHORT"),
                     read(standardImplementation(loop), "BHT*XX~NM1*LONG***A*X~NM1*XX***B*XX~"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testStandardErrorsWritten(boolean loop) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        EDIStreamWriter writer = writer(standardImplementation(loop), stream, false, true);
        write(writer, "NM1", "LONG", "", "", "A", "XX");
        writer.flush();
        assertEquals(Collections.singletonList("NM11 DATA_ELEMENT_TOO_LONG"), errors);
        assertEquals("NM1*LONG***A*XX~", nm1(stream));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testElementsFormatted(boolean loop) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        EDIStreamWriter writer = writer(standardImplementation(loop), stream, true, true);
        write(writer, "NM1", "X", "", "", "A", "X");
        writer.flush();
        assertEquals(Collections.emptyList(), errors);
        assertEquals("NM1*X ***A*X ~", nm1(stream));
    }

    @Test
    void testRejectedElementThrownWhenWritten() throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        EDIStreamWriter writer = writer(standardImplementation(false), stream, false, false);
        writer.writeStartSegment("NM1");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, () -> writer.writeElement("LONG"));
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, thrown.getError());
        writer.endElement();
        writer.writeEmptyElement().writeEmptyElement().writeElement("A").writeElement("XX").writeEndSegment();
        writer.flush();
        assertEquals("NM1****A*XX~", nm1(stream));
    }

    @Test
    void testImplementationCodeValues() throws Exception {
        Schema schema = segments(segment("A", any(1), code(2, "X")), segment("B", any(1), code(2, "Y")));
        assertEquals(Collections.singletonList("NM12 IMPLEMENTATION_INVALID_CODE_VALUE"),
                     read(schema, "BHT*XX~NM1*XX*X**A*XX~NM1*XX*X**B*XX~"));
    }

    @Test
    void testValueInvalidForStandardReportedOnce() throws Exception {
        Schema schema = segments(segment("A", any(1), code(2, "X")), segment("B", any(1), code(2, "Y")));
        assertEquals(Collections.singletonList("NM12 DATA_ELEMENT_TOO_LONG"), read(schema, "BHT*XX~NM1*XX*XXX**A*XX~"));
    }

    @Test
    void testComponentsValidated() throws Exception {
        String composite = "<composite position='3'><sequence><element position='1'><enumeration><value>%s</value></enumeration></element></sequence></composite>";
        Schema schema = segments(segment("A", any(1), any(2), String.format(composite, "C1")),
                                 segment("B", any(1), any(2), String.format(composite, "C2")));
        assertEquals(Arrays.asList("NM13-1 IMPLEMENTATION_INVALID_CODE_VALUE", "NM13-2 IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT"),
                     read(schema, "BHT*XX~NM1*XX*X*C1*A*XX~NM1*XX*X*C1:Z*B*XX~"));
    }

    @Test
    void testUnusedCompositeReportedOnce() throws Exception {
        assertEquals(Collections.singletonList("NM13 IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT"),
                     read(standardImplementation(false), "BHT*XX~NM1*XX**C1:Z*A*XX~"));
    }

    @Test
    void testDiscriminatorIsLaterComponent() throws Exception {
        String nm1 = "<segment type='NM1' code='NM1%1$s' discriminator='3.2' maxOccurs='3'><sequence><element position='1'/><element position='2'/>"
                + "<composite position='3'><sequence><element position='1'><enumeration><value>C%1$s</value></enumeration></element>"
                + "<element position='2'><enumeration><value>%1$s</value></enumeration></element></sequence></composite></sequence></segment>";
        Schema schema = segments(String.format(nm1, "A"), String.format(nm1, "B"));
        assertEquals(Collections.singletonList("NM13-1 IMPLEMENTATION_INVALID_CODE_VALUE"),
                     read(schema, "BHT*XX~NM1*XX*X*CA:A~NM1*XX*X*CA:B~"));
    }

    @Test
    void testMinimumRepetitions() throws Exception {
        String repeated = "<element position='1' minOccurs='2' maxOccurs='3'/>";
        Schema schema = segments(segment("A", repeated), segment("B", repeated));
        assertEquals(Collections.singletonList("NM11 IMPLEMENTATION_TOO_FEW_REPETITIONS"),
                     read(schema, "BHT*XX~NM1*XX^XX***A*XX~NM1*XX***B*XX~"));
    }

    @Test
    void testRequiredElementsOfLaterOccurrence() throws Exception {
        String required = "<element position='1' minOccurs='1'/>";
        Schema schema = segments(segment("A", required), segment("B", required));
        assertEquals(Arrays.asList("NM11 REQUIRED_DATA_ELEMENT_MISSING", "NM15 REQUIRED_DATA_ELEMENT_MISSING"),
                     read(schema, "BHT*XX~NM1*XX***A*XX~NM1****A~"));
    }

    @Test
    void testNoImplementationSelected() throws Exception {
        assertEquals(Arrays.asList("NM11 DATA_ELEMENT_TOO_LONG", "NM15 IMPLEMENTATION_UNUSED_SEGMENT_PRESENT"),
                     read(standardImplementation(false), "BHT*XX~NM1*LONG***Z*XX~"));
    }

    @Test
    void testDiscriminatedSegmentIsFirstInTransaction() throws Exception {
        Schema schema = schema("<transaction><sequence><segment type='NM1' maxOccurs='5'/></sequence></transaction><implementation><sequence>"
                + segment("A", any(1)) + segment("B", any(1)) + "</sequence></implementation>");
        assertEquals(Collections.singletonList("NM11 DATA_ELEMENT_TOO_LONG"),
                     read(schema, "NM1*XX***A*XX~NM1*LONG***B*XX~"));
    }

    @Test
    void testRepeatedCompositeWritten() throws Exception {
        String composite = "<composite position='3' minOccurs='2' maxOccurs='2'><sequence><element position='1'/><element position='2' minOccurs='1'/></sequence></composite>";
        Schema schema = segments(segment("A", any(1), any(2), composite), segment("B", any(1), any(2)));
        EDIStreamWriter writer = writer(schema, new ByteArrayOutputStream(), false, true);

        writeRepeatedComposite(writer, "Y", "Y", "A");
        assertEquals(Collections.emptyList(), errors);

        // Required in each repetition
        writeRepeatedComposite(writer, "Y", "", "A");
        assertEquals(Collections.singletonList("NM13-2 REQUIRED_DATA_ELEMENT_MISSING"), errors);
        errors.clear();

        writeRepeatedComposite(writer, "", "Y", "A");
        assertEquals(Collections.singletonList("NM13-2 REQUIRED_DATA_ELEMENT_MISSING"), errors);
        errors.clear();

        // Reported for each repetition
        writeRepeatedComposite(writer, "Y", "Y", "B");
        assertEquals(Collections.nCopies(2, "NM13 IMPLEMENTATION_UNUSED_DATA_ELEMENT_PRESENT"), errors);
    }

    @ParameterizedTest
    @CsvSource({
        "C1:Y^C2:Z,        3.1-1=C1 3.1-2=Y 3.2-1=C2 3.2-2=Z",
        "C1:Y^C2:Z^C3:W,   3.1-1=C1 3.1-2=Y 3.2-1=C2 3.2-2=Z 3.3-1=C3 3.3-2=W",
        "C1^C2:Z^C3,       3.1-1=C1 3.2-1=C2 3.2-2=Z 3.3-1=C3",
        "C1:Y^C2^C3:W,     3.1-1=C1 3.1-2=Y 3.2-1=C2 3.3-1=C3 3.3-2=W"
    })
    void testRepeatedCompositeRead(String composites, String expected) throws Exception {
        String composite = "<composite position='3' maxOccurs='3'/>";
        String standard = "<transaction><sequence><segment type='BHT'/><segment type='NM1' maxOccurs='5'/></sequence></transaction>";
        String segments = "BHT*XX~NM1*XX^YY*X*" + composites + "*A*XX~";
        expected = "1.1=XX 1.2=YY 2.1=X " + expected + " 4.1=A 5.1=XX";

        for (Schema schema : Arrays.asList(schema(standard),
                                           segments(segment("A", ANY_REPEATED, any(2), composite), segment("B", ANY_REPEATED, any(2), composite)),
                                           loops(loop("A", ANY_REPEATED, any(2), composite), loop("B", ANY_REPEATED, any(2), composite)))) {
            values.clear();
            assertEquals(Collections.emptyList(), read(schema, segments));
            assertEquals(expected, String.join(" ", values));
        }
    }

    static void writeRepeatedComposite(EDIStreamWriter writer, String component1, String component2, String discriminator) throws Exception {
        writer.writeStartSegment("NM1").writeElement("XX").writeEmptyElement();
        writer.writeStartElement().writeComponent("C1").writeComponent(component1).endElement();
        writer.writeRepeatElement().writeComponent("C2").writeComponent(component2).endElement();
        writer.writeElement(discriminator).writeElement("XX").writeEndSegment();
    }

    /** The UNH segment has no message type, so constraints that depend on the version are not known */
    @Test
    void testVersionNotKnown() throws Exception {
        Schema schema = schema("<transaction><sequence><segment type='NM9' maxOccurs='5'/></sequence></transaction><implementation><sequence>"
                + "<segment type='NM9' code='NM9A' discriminator='3'><sequence>" + code(1, "AA") + any(2) + code(3, "A") + "</sequence></segment>"
                + "<segment type='NM9' code='NM9B' discriminator='3'><sequence>" + code(1, "BB") + any(2) + code(3, "B") + "</sequence></segment>"
                + "</sequence></implementation><segmentType name='NM9'><sequence><element type='E4'/><element type='E1'/><element type='E2'/></sequence></segmentType>");
        String edi = "UNB+UNOA:3+S+R+200301:1430+REF1'UNH+1'NM9+XXXX+LONG+A'NM9+AA+XX+B'UNT+4+1'UNZ+1+REF1'";
        read(schema, edi.getBytes(StandardCharsets.UTF_8), "NM9");

        // The second value is validated when it is received, and the first at the end of the segment
        assertEquals(Arrays.asList("NM92 DATA_ELEMENT_TOO_LONG",
                                   "NM91 DATA_ELEMENT_TOO_LONG",
                                   "NM91 IMPLEMENTATION_INVALID_CODE_VALUE"),
                     errors);
    }
}
