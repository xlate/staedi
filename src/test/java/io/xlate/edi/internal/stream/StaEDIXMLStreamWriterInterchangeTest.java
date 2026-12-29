package io.xlate.edi.internal.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.io.StringWriter;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stax.StAXResult;
import javax.xml.transform.stax.StAXSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;

import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDINamespaces;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamWriter;

/**
 * The INTERCHANGE element of the XML starts and ends the interchange, and its
 * attributes give the standard and version.
 */
class StaEDIXMLStreamWriterInterchangeTest {

    static final String X12 = "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *200301*1430*^*00501*000000001*0*P*:~IEA*0*000000001~";
    static final String EDIFACT_3 = "UNB+UNOA:3+S+R+200301:1430+REF1'UNH+1+INVOIC:D:96A:UN'UNT+2+1'UNZ+1+REF1'";
    static final String EDIFACT_4 = "UNB+UNOA:4:::02+S+R+20200301:1430+REF1'UNH+1+INVOIC:D:96A:UN'UNT+2+1'UNZ+1+REF1'";
    static final String TRADACOMS = "STX=ANA:1+S:SENDER+R:RECEIVER+200914:134900+R1'MHD=1+ORDHDR:9'MTR=2'END=1'";

    ByteArrayOutputStream stream;
    EDIStreamWriter ediWriter;
    XMLStreamWriter it;

    @BeforeEach
    void setUp() {
        stream = new ByteArrayOutputStream();
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ediWriter = factory.createEDIStreamWriter(stream);
        it = factory.createXMLStreamWriter(ediWriter);
    }

    static Schema controlSchema(String standard, String... version) throws Exception {
        return SchemaFactory.newFactory().getControlSchema(standard, version);
    }

    static String toXml(String edi) throws Exception {
        EDIInputFactory factory = EDIInputFactory.newFactory();
        XMLStreamReader reader = factory.createXMLStreamReader(factory.createEDIStreamReader(new ByteArrayInputStream(edi.getBytes())));
        reader.next();
        StringWriter xml = new StringWriter();
        TransformerFactory.newInstance().newTransformer().transform(new StAXSource(reader), new StreamResult(xml));
        return xml.toString();
    }

    static void copy(String xml, XMLStreamWriter writer) throws Exception {
        TransformerFactory.newInstance().newTransformer().transform(new StreamSource(new StringReader(xml)), new StAXResult(writer));
    }

    void startInterchange(String standard, String version) throws XMLStreamException {
        it.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        it.writeAttribute("standard", standard);
        it.writeAttribute("version", version);
    }

    /** Write the header up to the end of UNB01 */
    void writeSyntax(String identifier, String version) throws XMLStreamException {
        it.writeStartElement(EDINamespaces.SEGMENTS, "UNB");
        it.writeStartElement(EDINamespaces.COMPOSITES, "UNB01");
        it.writeStartElement(EDINamespaces.ELEMENTS, "UNB01-01");
        it.writeCharacters(identifier);
        it.writeEndElement();
        it.writeStartElement(EDINamespaces.ELEMENTS, "UNB01-02");
        it.writeCharacters(version);
        it.writeEndElement();
        it.writeEndElement();
    }

    @ParameterizedTest
    @ValueSource(strings = { X12, EDIFACT_3, EDIFACT_4, TRADACOMS })
    void testCopied(String edi) throws Exception {
        copy(toXml(edi), it);
        assertEquals(edi, stream.toString());
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "false, true", "true, false", "true, true" })
    void testSeveralInterchanges(boolean newXmlWriter, boolean wrapped) throws Exception {
        if (wrapped) {
            // An implementation of the application that passes each call to the writer
            ediWriter = Mockito.mock(EDIStreamWriter.class, AdditionalAnswers.delegatesTo(ediWriter));
            it = EDIOutputFactory.newFactory().createXMLStreamWriter(ediWriter);
        }
        copy(toXml(EDIFACT_3), it);
        copy(toXml(X12), newXmlWriter ? EDIOutputFactory.newFactory().createXMLStreamWriter(ediWriter) : it);
        assertEquals(EDIFACT_3 + X12, stream.toString());
    }

    @Test
    void testControlSchemaSelectedByAttributes() throws Exception {
        startInterchange("EDIFACT", "UNOA.3");
        writeSyntax("UNOA", "3");
        assertSame(controlSchema(Standards.EDIFACT, "UNOA", "3"), ediWriter.getControlSchema());
    }

    @Test
    void testWithoutAttributes() throws Exception {
        copy(toXml(EDIFACT_3).replaceFirst("standard=\"EDIFACT\"", "").replaceFirst("version=\"UNOA.3\"", ""), it);
        assertEquals(EDIFACT_3, stream.toString());
        assertNull(ediWriter.getControlSchema());
    }

    @Test
    void testAttributesIgnoredWhenControlSchemaSet() throws Exception {
        Schema schema = controlSchema(Standards.EDIFACT, "UNOA", "3");
        ediWriter.setControlSchema(schema);
        startInterchange("X12", "00501");
        writeSyntax("UNOA", "3");
        assertSame(schema, ediWriter.getControlSchema());
    }

    @Test
    void testHeaderDiffersFromAttributes() throws Exception {
        startInterchange("X12", "00501");
        XMLStreamException thrown = assertThrows(XMLStreamException.class, () -> it.writeStartElement(EDINamespaces.SEGMENTS, "UNB"));
        assertInstanceOf(EDIStreamException.class, thrown.getCause());
    }

    @Test
    void testVersionNotFound() throws Exception {
        startInterchange("X12", "00000");
        XMLStreamException thrown = assertThrows(XMLStreamException.class, () -> it.writeStartElement(EDINamespaces.SEGMENTS, "ISA"));
        assertInstanceOf(EDIStreamException.class, thrown.getCause());
    }

    @ParameterizedTest
    @ValueSource(strings = { "standard", "version" })
    void testBothAttributesRequired(String attribute) throws Exception {
        it.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        it.writeAttribute("", attribute, "X12");
        XMLStreamException thrown = assertThrows(XMLStreamException.class, () -> it.writeStartElement(EDINamespaces.SEGMENTS, "ISA"));
        assertEquals(StaEDIXMLStreamWriter.MSG_INCOMPLETE_ATTRIBUTES, thrown.getMessage());
    }

    @Test
    void testOtherAttributesNotSupported() throws Exception {
        it.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        assertThrows(UnsupportedOperationException.class, () -> it.writeAttribute("other", "X12"));
        assertThrows(UnsupportedOperationException.class, () -> it.writeAttribute("urn:other", "standard", "X12"));
        assertThrows(UnsupportedOperationException.class, () -> it.writeAttribute("o", "urn:other", "standard", "X12"));
        it.writeStartElement(EDINamespaces.SEGMENTS, "ISA");
        assertThrows(UnsupportedOperationException.class, () -> it.writeAttribute("standard", "X12"));
    }

    @Test
    void testEndDocumentEndsOpenElements() throws Exception {
        it.writeStartDocument();
        it.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        writeSyntax("UNOA", "3");
        it.writeEndDocument();
        assertEquals("UNB+UNOA:3'", stream.toString());
        assertThrows(IllegalStateException.class, () -> ediWriter.endInterchange());
    }

    @Test
    void testInterchangeStartedByApplication() throws Exception {
        ediWriter.startInterchange();
        it.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        writeSyntax("UNOA", "3");
        it.writeEndElement();
        it.writeEndElement();
        ediWriter.writeStartSegment("UNZ").writeElement("0").writeElement("REF1").writeEndSegment(); // Not ended
        it.writeEndDocument();
        assertEquals("UNB+UNOA:3'UNZ+0+REF1'", stream.toString());
        assertThrows(IllegalStateException.class, () -> ediWriter.endInterchange());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testOtherWriterImplementation(boolean schemaSet) throws Exception {
        ediWriter = Mockito.mock(EDIStreamWriter.class);
        Mockito.when(ediWriter.getControlSchema()).thenReturn(schemaSet ? Mockito.mock(Schema.class) : null);
        it = new StaEDIXMLStreamWriter(ediWriter);
        startInterchange("EDIFACT", "UNOA.3");
        it.writeEndDocument();
        Mockito.verify(ediWriter, Mockito.times(schemaSet ? 1 : 0)).startInterchange();
        Mockito.verify(ediWriter, Mockito.times(schemaSet ? 0 : 1)).startInterchange("EDIFACT", "UNOA", "3");
        Mockito.verify(ediWriter).endInterchange();
    }
}
