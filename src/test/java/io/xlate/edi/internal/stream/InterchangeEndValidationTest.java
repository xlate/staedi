package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDINamespaces;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;

/**
 * Segments that are still required when the interchange is ended are reported.
 */
class InterchangeEndValidationTest {

    static final String[] ISA = { "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
                                  "200301", "1430", "^", "00501", "000000001", "0", "P", ":" };
    static final String TRANSACTION = "<transaction><sequence>"
            + "<segment type=\"BGM\" minOccurs=\"1\"/><segment type=\"DTM\" minOccurs=\"%d\"/>"
            + "</sequence></transaction>";
    static final String TYPES = "<elementType name=\"E001\" base=\"string\" maxLength=\"3\"/>"
            + "<segmentType name=\"BGM\"><sequence><element type=\"E001\"/></sequence></segmentType>"
            + "<segmentType name=\"DTM\"><sequence><element type=\"E001\"/></sequence></segmentType>";
    static final String IMPLEMENTATION = "<implementation><sequence>"
            + "<segment type=\"BGM\" minOccurs=\"1\"/><segment type=\"DTM\" minOccurs=\"1\"/>"
            + "</sequence></implementation>";

    EDIOutputFactory factory;
    ByteArrayOutputStream stream;
    List<String> errors;

    @BeforeEach
    void setUp() {
        factory = EDIOutputFactory.newFactory();
        stream = new ByteArrayOutputStream();
        errors = new ArrayList<>();
    }

    EDIStreamWriter reportingWriter() {
        factory.setErrorReporter((error, writer, location, data, typeReference) -> errors.add(data + " " + error));
        return factory.createEDIStreamWriter(stream);
    }

    static Schema transactionSchema(boolean implementation) throws Exception {
        String schema = "<schema xmlns=\"http://xlate.io/EDISchema/v4\">"
                + String.format(TRANSACTION, implementation ? 0 : 1)
                + (implementation ? IMPLEMENTATION : "")
                + TYPES
                + "</schema>";
        return SchemaFactory.newFactory().createSchema(new ByteArrayInputStream(schema.getBytes()));
    }

    static void unb(EDIStreamWriter writer) throws EDIStreamException {
        writer.startInterchange(Standards.EDIFACT, "UNOA", "3");
        write(writer, "UNB", new String[] { "UNOA", "3" }, "S", "R", new String[] { "200301", "1430" }, "REF1");
    }

    static void unh(EDIStreamWriter writer) throws EDIStreamException {
        write(writer, "UNH", "1", new String[] { "INVOIC", "D", "96A", "UN" });
    }

    static void isaGs(EDIStreamWriter writer) throws EDIStreamException {
        writer.startInterchange(Standards.X12, "00501");
        write(writer, "ISA", (Object[]) ISA);
        write(writer, "GS", "FA", "SENDER", "RECEIVER", "20200301", "1430", "1", "X", "005010");
    }

    @Test
    void testInterchangeTrailerMissing() throws Exception {
        EDIStreamWriter writer = reportingWriter();
        unb(writer);
        unh(writer);
        write(writer, "UNT", "2", "1");
        writer.endInterchange();
        assertEquals(Collections.singletonList("UNZ MANDATORY_SEGMENT_MISSING"), errors);
    }

    @Test
    void testTrailersOfOpenStructuresMissing() throws Exception {
        EDIStreamWriter writer = reportingWriter();
        isaGs(writer);
        write(writer, "ST", "997", "0001");
        writer.endInterchange();
        assertEquals(Arrays.asList("SE MANDATORY_SEGMENT_MISSING",
                                   "GE MANDATORY_SEGMENT_MISSING",
                                   "IEA MANDATORY_SEGMENT_MISSING"),
                     errors);
    }

    @Test
    void testTradacomsTrailerMissing() throws Exception {
        EDIStreamWriter writer = reportingWriter();
        writer.startInterchange(Standards.TRADACOMS, "ANA", "1");
        write(writer, "STX", new String[] { "ANA", "1" }, new String[] { "5000000000000" }, new String[] { "5010000000000" },
              new String[] { "070315", "130233" }, "000007");
        writer.endInterchange();
        assertEquals(Collections.singletonList("END MANDATORY_SEGMENT_MISSING"), errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testTransactionIncomplete(boolean implementation) throws Exception {
        EDIStreamWriter writer = reportingWriter();
        writer.setTransactionSchema(transactionSchema(implementation));
        unb(writer);
        unh(writer);
        write(writer, "BGM", "380");
        writer.endInterchange();
        assertEquals(Arrays.asList(implementation ? "DTM IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE" : "DTM MANDATORY_SEGMENT_MISSING",
                                   "UNT MANDATORY_SEGMENT_MISSING",
                                   "UNZ MANDATORY_SEGMENT_MISSING"),
                     errors);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testTransactionWithHeaderOnly(boolean implementation) throws Exception {
        EDIStreamWriter writer = reportingWriter();
        writer.setTransactionSchema(transactionSchema(implementation));
        unb(writer);
        unh(writer);
        writer.endInterchange();

        List<String> expected = new ArrayList<>();
        expected.add("BGM MANDATORY_SEGMENT_MISSING");
        if (implementation) {
            expected.add("BGM IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE");
            expected.add("DTM IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE");
        } else {
            expected.add("DTM MANDATORY_SEGMENT_MISSING");
        }
        expected.add("UNT MANDATORY_SEGMENT_MISSING");
        expected.add("UNZ MANDATORY_SEGMENT_MISSING");
        assertEquals(expected, errors);
    }

    @Test
    void testExceptionThrownOnce() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        unb(writer);
        unh(writer);
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endInterchange);
        assertEquals("UNT", thrown.getData());
        assertEquals("UNZ", thrown.getNextException().getData());
        writer.endInterchange();
        assertThrows(IllegalStateException.class, writer::endInterchange); // Ended by the second call
    }

    @Test
    void testTrailersWrittenAfterException() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        unb(writer);
        unh(writer);
        assertThrows(EDIValidationException.class, writer::endInterchange);
        write(writer, "UNT", "2", "1");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endInterchange);
        assertEquals("UNZ", thrown.getData());
        write(writer, "UNZ", "1", "REF1");
        writer.endInterchange();
        assertEquals("UNB+UNOA:3+S+R+200301:1430+REF1'UNH+1+INVOIC:D:96A:UN'UNT+2+1'UNZ+1+REF1'", stream.toString());
    }

    @Test
    void testNothingWritten() throws Exception {
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange(Standards.EDIFACT, "UNOA", "3");
        writer.endInterchange();
        assertEquals("", stream.toString());
    }

    @Test
    void testXMLWriter() throws Exception {
        EDIStreamWriter ediWriter = factory.createEDIStreamWriter(stream);
        XMLStreamWriter writer = factory.createXMLStreamWriter(ediWriter);
        writer.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        writer.writeAttribute("standard", "X12");
        writer.writeAttribute("version", "00501");
        writer.writeStartElement(EDINamespaces.SEGMENTS, "ISA");
        int position = 0;
        for (String value : ISA) {
            writer.writeStartElement(EDINamespaces.ELEMENTS, String.format("ISA%02d", ++position));
            writer.writeCharacters(value);
            writer.writeEndElement();
        }
        writer.writeEndElement();
        XMLStreamException thrown = assertThrows(XMLStreamException.class, writer::writeEndElement);
        assertEquals("IEA", assertInstanceOf(EDIValidationException.class, thrown.getCause()).getData());
        writer.writeEndElement();
        assertThrows(IllegalStateException.class, ediWriter::endInterchange); // Ended by the second call
    }
}
