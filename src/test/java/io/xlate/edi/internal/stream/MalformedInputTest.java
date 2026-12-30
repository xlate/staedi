package io.xlate.edi.internal.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;

import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDINamespaces;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;

/** Input that is intended to use excessive resources or to alter the output */
class MalformedInputTest {

    static final String ISA = "ISA*00*          *00*          *ZZ*ReceiverID     *ZZ*Sender         *050812*1953*^*00501*508121953*0*P*:~";
    static final String GS = "GS*HC*S*R*20050812*1953*1*X*005010X222~";
    static final String TRAILERS = "GE*1*1~IEA*1*508121953~";
    static final String HL_SCHEMA = "/x12/005010/837-hierarchical-level-enabled.xml";

    static String repeat(String value, int count) {
        return String.join("", Collections.nCopies(count, value));
    }

    static InputStream stream(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    static Schema schema(String body) throws EDISchemaException {
        return SchemaFactory.newFactory().createSchema(stream("<schema xmlns='http://xlate.io/EDISchema/v4'>" + body + "</schema>"));
    }

    static int readAll(String edi, Schema transactionSchema) throws Exception {
        EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream(edi));
        int values = 0;

        while (reader.hasNext()) {
            switch (reader.next()) {
            case START_TRANSACTION:
                reader.setTransactionSchema(transactionSchema);
                break;
            case ELEMENT_DATA:
                values++;
                break;
            default:
                break;
            }
        }

        return values;
    }

    static void assertLimited(String edi, Schema transactionSchema) {
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> readAll(edi, transactionSchema));
        assertTrue(thrown.getMessage().contains("EDIE006"), thrown::getMessage);
    }

    @Test
    void testTransactionHeaderLimit() throws Exception {
        // ISA (16), GS (8), SE (2), GE (2), and IEA (2)
        assertEquals(1000 + 30, readAll(ISA + GS + "ST" + repeat("*1", 1000) + "~SE*2*0001~" + TRAILERS, null));
        assertLimited(ISA + GS + "ST" + repeat("*1", 1001) + "~SE*2*0001~" + TRAILERS, null);
        assertLimited(ISA + GS + "ST*837*0001*" + repeat("1^", 1001) + "1~SE*2*0001~" + TRAILERS, null);
        assertLimited(ISA + GS + "ST*837*0001*" + repeat("1:", 1001) + "1~SE*2*0001~" + TRAILERS, null);
    }

    @ParameterizedTest
    @CsvSource({ "STX=ANA:1, +", "UNB+UNOA, :", "UNA:+.? 'UNB+UNOA, :" })
    void testInterchangeHeaderLimit(String start, String delimiter) {
        assertLimited(start + repeat(delimiter, 1001), null);
    }

    @Test
    void testHierarchicalLevelLimit() throws Exception {
        Schema schema = SchemaFactory.newFactory().createSchema(getClass().getResource(HL_SCHEMA));
        assertLimited(ISA + GS + "ST*837*0001*005010X222~BHT*0019*00*1*20050812*1953*CH~HL*1" + repeat("*", 1001) + "~", schema);
    }

    @Test
    void testUnknownVersionLimit() throws Exception {
        Schema schema = schema("<transaction><sequence><segment type='S01'/></sequence></transaction>"
                + "<elementType name='E1' base='string' maxLength='5'><version minVersion='005010' maxLength='9'/></elementType>"
                + "<segmentType name='S01'><sequence><element type='E1' maxOccurs='99'/></sequence></segmentType>");
        // Each repetition is given to the application, but is also held to be validated with the version
        assertLimited("UNB+UNOA:4+S+R+20050812:1953+1'UNH+1'S01+" + repeat("A*", 1001) + "A'", schema);
    }

    @Test
    void testStreamedSegmentNotLimited() throws Exception {
        assertEquals(16 + 5000, readAll(ISA + "GS" + repeat("*1", 5000 - 2) + "~IEA*1*508121953~", null));
    }

    @Test
    void testReadingStopsAfterLimit() throws Exception {
        EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream("STX=ANA:1" + repeat("+", 5000)));
        EDIStreamException first = assertThrows(EDIStreamException.class, reader::next);
        assertTrue(first.getMessage().contains("EDIE006"));
        assertThrows(EDIStreamException.class, () -> {
            while (reader.hasNext()) {
                reader.next();
            }
        });
        assertTrue(first.getLocation().getCharacterOffset() < 1100);
    }

    @Test
    void testEventsOfRejectedSegmentNotReturned() throws Exception {
        EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(stream(ISA + GS + "ST" + repeat("*1", 1001) + "~SE*2*0001~" + TRAILERS));

        EDIStreamException first = assertThrows(EDIStreamException.class, () -> {
            while (true) {
                reader.next();
            }
        });
        assertTrue(first.getMessage().contains("EDIE006"));
        assertEquals("ST", first.getLocation().getSegmentTag());
        assertEquals(1001, first.getLocation().getElementPosition());
        assertThrows(EDIStreamException.class, reader::next);
        assertThrows(EDIStreamException.class, reader::next);
    }

    @Test
    void testManyNestedLevelsClosedInOrder() throws Exception {
        Schema schema = SchemaFactory.newFactory().createSchema(getClass().getResource(HL_SCHEMA));
        StringBuilder edi = new StringBuilder(ISA + GS + "ST*837*0001*005010X222~BHT*0019*00*1*20050812*1953*CH~HL*1**20*1~");
        for (int i = 2; i <= 50; i++) {
            edi.append("HL*").append(i).append('*').append(i - 1).append("*20*1~");
        }
        edi.append("HL*51*1*20*0~SE*54*0001~").append(TRAILERS);

        EDIStreamReader reader = EDIInputFactory.newFactory().createEDIStreamReader(stream(edi.toString()));
        int open = 0;
        int deepest = 0;
        int openAtLast = -1;

        while (reader.hasNext()) {
            EDIStreamEvent event = reader.next();
            if (event == EDIStreamEvent.START_TRANSACTION) {
                reader.setTransactionSchema(schema);
            } else if (event == EDIStreamEvent.START_LOOP && "L0002".equals(reader.getReferenceCode())) {
                deepest = Math.max(deepest, ++open);
                openAtLast = open;
            } else if (event == EDIStreamEvent.END_LOOP && "L0002".equals(reader.getReferenceCode())) {
                open--;
            }
        }

        assertEquals(50, deepest);
        assertEquals(2, openAtLast);
        assertEquals(0, open);
    }

    static void readWrapped(String transactionType) throws Exception {
        EDIInputFactory factory = EDIInputFactory.newFactory();
        factory.setProperty(EDIInputFactory.XML_WRAP_TRANSACTION_CONTENTS, true);
        EDIStreamReader reader = factory.createEDIStreamReader(stream(ISA + GS + "ST*" + transactionType + "*0001~AK1*HC*1~SE*3*0001~" + TRAILERS));
        XMLStreamReader xml = factory.createXMLStreamReader(factory.createFilteredReader(reader, r -> !r.getEventType().isError()));

        while (xml.hasNext()) {
            xml.next();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "y><z/><q", "99 a='1'", "a/b", "\u00D7" })
    void testWrapperNameInvalid(String transactionType) {
        XMLStreamException thrown = assertThrows(XMLStreamException.class, () -> readWrapped(transactionType));
        assertTrue(thrown.getMessage().contains("not valid in an XML element name"), thrown::getMessage);
    }

    /** Not read as input: the test output is logged to the XML test report, which can not have these characters */
    @ParameterizedTest
    @ValueSource(ints = { 0x1, 0xD800, 0xFFFE, 0xFFFF })
    void testNameCharacterInvalid(int character) {
        assertFalse(StaEDIXMLStreamReader.NAME_CHARACTERS.matcher(new String(Character.toChars(character))).matches());
    }

    @ParameterizedTest
    @ValueSource(strings = { "837", "A_b.c-9", "\u00C9", "\uD840\uDC00" })
    void testWrapperNameValid(String transactionType) throws Exception {
        readWrapped(transactionType);
    }

    static StaEDIXMLStreamWriter compositeWriter(ByteArrayOutputStream output) throws Exception {
        StaEDIXMLStreamWriter writer = new StaEDIXMLStreamWriter(EDIOutputFactory.newFactory().createEDIStreamWriter(output));
        writer.writeStartDocument();
        writer.writeStartElement(EDINamespaces.LOOPS, "INTERCHANGE");
        writer.writeStartElement(EDINamespaces.SEGMENTS, "UNB");
        writer.writeStartElement(EDINamespaces.COMPOSITES, "UNB01");
        return writer;
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNB01-101", "UNB01-2147483647" })
    void testSkippedComponentLimit(String name) throws Exception {
        StaEDIXMLStreamWriter writer = compositeWriter(new ByteArrayOutputStream());
        XMLStreamException thrown = assertThrows(XMLStreamException.class,
                                                 () -> writer.writeStartElement(EDINamespaces.ELEMENTS, name));
        assertEquals(String.format(StaEDIXMLStreamWriter.MSG_INVALID_COMPONENT_POSITION, "{urn:xlate.io:staedi:names:elements}" + name),
                     thrown.getMessage());
        writer.writeStartElement(EDINamespaces.ELEMENTS, "UNB01-100"); // 99 are skipped
    }

    @Test
    void testManyComponentsWritten() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        StaEDIXMLStreamWriter writer = compositeWriter(output);

        for (int i = 1; i <= 150; i++) {
            writer.writeStartElement(EDINamespaces.ELEMENTS, String.format("UNB01-%02d", i));
            writer.writeCharacters("A");
            writer.writeEndElement();
        }

        writer.writeEndElement();
        writer.writeStartElement(EDINamespaces.ELEMENTS, "UNB02");
        writer.writeCharacters("B");
        writer.writeEndElement();
        writer.flush();
        assertTrue(output.toString("UTF-8").startsWith("UNB+" + repeat("A:", 149) + "A+B"), output::toString);
    }

    static JsonParser jsonParser(String segment, String dataType) throws Exception {
        Schema schema = schema("<transaction><sequence><segment type='S01'/></sequence></transaction>"
                + "<elementType name='E1' base='decimal' maxLength='18'/>"
                + "<compositeType name='C1'><sequence><element type='E1'/></sequence></compositeType>"
                + "<segmentType name='S01'><sequence>" + dataType + "</sequence></segmentType>");
        EDIInputFactory factory = EDIInputFactory.newFactory();
        EDIStreamReader reader = factory.createEDIStreamReader(stream(ISA + GS + "ST*000*0001~" + segment + "~SE*3*0001~" + TRAILERS));

        return factory.createJsonParser(factory.createFilteredReader(reader, r -> {
            if (r.getEventType() == EDIStreamEvent.START_TRANSACTION) {
                r.setTransactionSchema(schema);
            }
            return !r.getEventType().isError();
        }), JsonParser.class);
    }

    static JsonParser decimal(String value) throws Exception {
        JsonParser parser = jsonParser("S01*" + value, "<element type='E1'/>");
        JsonToken token;

        do {
            token = parser.nextToken();
            assertNotNull(token);
        } while (token != JsonToken.VALUE_NUMBER_FLOAT);

        return parser;
    }

    @ParameterizedTest
    @ValueSource(strings = { "1E999999999", "1E99999999", "1E-99999999" })
    void testLargeExponent(String value) throws Exception {
        JsonParser parser = decimal(value);
        assertThrows(StreamConstraintsException.class, parser::getBigIntegerValue);
        assertEquals(0, parser.getLongValue());
        assertEquals(0, parser.getIntValue());
    }

    @ParameterizedTest
    @CsvSource({ "1E3, 1000", "12.5, 12", "-12.5, -12", "0.9, 0", "1E18, 1000000000000000000" })
    void testSmallExponent(String value, long expected) throws Exception {
        JsonParser parser = decimal(value);
        assertEquals(BigInteger.valueOf(expected), parser.getBigIntegerValue());
        assertEquals(expected, parser.getLongValue());
        assertEquals((int) expected, parser.getIntValue());
    }

    @ParameterizedTest
    @ValueSource(strings = { "S01*^1", "S01*1^2^3", "S01**5", "S01*" })
    void testCompositeReceivedAsElement(String segment) throws Exception {
        JsonParser parser = jsonParser(segment, "<composite type='C1'/>");
        JsonToken token = parser.nextToken();

        while (token != null) {
            token = parser.nextToken(); // No exception is expected
        }

        assertTrue(parser.getParsingContext().inRoot());
    }

    @Test
    void testSchemaWithDocumentType() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(200);
            String url = "http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort();
            String root = "<schema xmlns='http://xlate.io/EDISchema/v4'><transaction><sequence/></transaction></schema>";

            for (String type : new String[] {
                    "<!DOCTYPE schema SYSTEM '" + url + "'>",
                    "<!DOCTYPE schema [<!ENTITY % p SYSTEM '" + url + "'> %p;]>" }) {
                SchemaFactory factory = SchemaFactory.newFactory();
                InputStream input = stream(type + root);
                assertThrows(EDISchemaException.class, () -> factory.createSchema(input));
            }

            assertThrows(SocketTimeoutException.class, server::accept);
        }
    }
}
