/*******************************************************************************
 * Copyright 2017 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 ******************************************************************************/
package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.normalizeLines;
import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import io.xlate.edi.internal.schema.SchemaUtils;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIOutputErrorReporter;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants;
import io.xlate.edi.stream.EDIStreamConstants.Delimiters;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.EDIStreamWriter;
import io.xlate.edi.stream.EDIValidationException;
import io.xlate.edi.stream.Location;
import io.xlate.edi.test.StaEDITestUtil;

@SuppressWarnings("resource")
class StaEDIStreamWriterTest {

    private static final String TEST_HEADER_X12 = "ISA*00*          *00*          *ZZ*ReceiverID     *ZZ*Sender         *050812*1953*^*00501*508121953*0*P*:~";

    private void writeHeader(EDIStreamWriter writer) throws EDIStreamException {
        // TEST_HEADER_X12
        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("ZZ").writeElement("ReceiverID     ");
        writer.writeElement("ZZ").writeElement("Sender         ");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("^");
        writer.writeElement("00501");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        writer.writeElement(":");
        writer.writeEndSegment();
    }

    static void unconfirmedBufferEquals(String expected, EDIStreamWriter writer) {
        StaEDIStreamWriter writerImpl = (StaEDIStreamWriter) writer;
        writerImpl.unconfirmedBuffer.mark();
        writerImpl.unconfirmedBuffer.flip();
        assertEquals(expected, writerImpl.unconfirmedBuffer.toString());
    }

    @Test
    void testGetProperty() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIStreamConstants.Delimiters.SEGMENT, '~');
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        Object segmentTerminator = writer.getProperty(EDIStreamConstants.Delimiters.SEGMENT);
        assertEquals(Character.valueOf('~'), segmentTerminator);
    }

    @Test
    void testGetNullProperty() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(1);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        assertThrows(IllegalArgumentException.class, () -> writer.getProperty(null));
    }

    @Test
    void testInvalidBooleanPropertyIsFalse() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, new Object());
        OutputStream stream = new ByteArrayOutputStream(1);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        assertTrue(writer instanceof StaEDIStreamWriter);
        assertEquals(false, ((StaEDIStreamWriter) writer).emptyElementTruncation);
    }

    @Test
    void testGetDelimitersIllegal() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        assertThrows(IllegalStateException.class, writer::getDelimiters);
    }

    @Test
    void testStartInterchange() {
        try {
            EDIOutputFactory factory = EDIOutputFactory.newFactory();
            OutputStream stream = new ByteArrayOutputStream(4096);
            EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
            writer.startInterchange();
        } catch (Exception e) {
            fail("Unexpected exception: " + e.getMessage());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "ISA", "UNA", "UNB", "STX" })
    void testStartInterchangeIllegal(String interchangeStartSegmentTag) throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment(interchangeStartSegmentTag);
        assertThrows(IllegalStateException.class, writer::startInterchange);
    }

    @Test
    void testEndInterchange() {
        try {
            EDIOutputFactory factory = EDIOutputFactory.newFactory();
            OutputStream stream = new ByteArrayOutputStream(4096);
            EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
            writer.startInterchange();
            writer.endInterchange();
        } catch (Exception e) {
            fail("Unexpected exception: " + e.getMessage());
        }
    }

    @Test
    void testEndInterchangeIllegal() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        assertThrows(IllegalStateException.class, writer::endInterchange);
    }

    @Test
    void testWriteStartSegment() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.flush();
        unconfirmedBufferEquals("ISA", writer);
    }

    @Test
    void testWriteInvalidHeaderElement() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement("           "); // Too long
        writer.writeElement("00").writeElement("           "); // Too long
        writer.writeElement("ZZ").writeElement("ReceiverID     ");
        writer.writeElement("ZZ").writeElement("Sender         ");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("^");
        writer.writeElement("00501");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        EDIStreamException thrown = assertThrows(EDIStreamException.class, () -> writer.writeElement(":"));
        assertEquals("Failed writing X12 header: Element delimiter '*' required in position 18 of X12 header but not found", thrown.getMessage());
    }

    @Test
    void testWriteStartSegmentIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        assertThrows(IllegalStateException.class, () -> writer.writeStartSegment("GS"));
    }

    @Test
    void testWriteEndSegment() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement().writeElementData("E1").endElement();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA*E1~", writer);
    }

    @Test
    void testWriteEndSegmentIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        assertThrows(IllegalStateException.class, writer::writeEndSegment);
    }

    @Test
    void testStartComponentIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        assertThrows(IllegalStateException.class, writer::startComponent);
    }

    @Test
    void testWriteStartElement() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement()
              .endElement()
              .writeStartElement()
              .endElement()
              .writeStartElement()
              .endElement()
              .writeStartElement()
              .endElement();
        writer.flush();
        unconfirmedBufferEquals("ISA****", writer);
    }

    @Test
    void testWriteStartElementIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.startComponent();
        assertThrows(IllegalStateException.class, writer::writeStartElement);
    }

    @Test
    void testWriteInvalidCharacter() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.writeElementData("\u0008\u0010"));
        assertEquals("Invalid character: 0x0008 in segment ISA at position 1, element 1", thrown.getMessage());
    }

    @Test
    void testWriteInvalidCharacterRepeatedComposite() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("FOO");
        writer.writeElement("BAR1");
        writer.writeRepeatElement(); // starts new element
        writer.writeComponent("BAR2");
        writer.writeComponent("BAR3");
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.writeComponent("\u0008\u0010"));
        assertEquals("Invalid character: 0x0008 in segment FOO at position 2, element 1 (occurrence 2), component 3", thrown.getMessage());
        Location l = thrown.getLocation();
        assertEquals("FOO", l.getSegmentTag());
        assertEquals(2, l.getSegmentPosition());
        assertEquals(1, l.getElementPosition());
        assertEquals(2, l.getElementOccurrence());
        assertEquals(3, l.getComponentPosition());
    }

    @Test
    void testWriteInvalidSegmentTag() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("G");
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.writeElement("FOO"));
        assertEquals("Invalid state: INVALID; output 0x002A", thrown.getMessage());
    }

    @Test
    void testWriteStartElementBinary() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElementBinary().writeEndSegment();
        writer.flush();
        assertEquals("BIN*~", stream.toString());
    }

    @Test
    void testWriteStartElementBinaryIllegal() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        assertThrows(IllegalStateException.class, writer::writeStartElementBinary);
    }

    @Test
    void testWriteBinaryDataIllegal() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        ByteBuffer binaryData = ByteBuffer.allocate(1);
        assertThrows(IllegalStateException.class, () -> writer.writeBinaryData(binaryData));
    }

    @Test
    void testStartComponentIllegalInElementBinary() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElementBinary();
        assertThrows(IllegalStateException.class, writer::startComponent);
    }

    @Test
    void testComponent() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement()
              .startComponent()
              .endComponent()
              .startComponent();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA*:~", writer);
    }

    @Test
    void testComponent_EmptyTruncated() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, true);
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement()
              .startComponent()
              .endComponent()
              .startComponent()
              .endComponent()
              .endElement()
              .writeEmptyElement();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();

        unconfirmedBufferEquals("ISA~", writer);
    }

    @Test
    void testComponentIllegal() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.startComponent();
        assertThrows(IllegalStateException.class, writer::startComponent); // Double
    }

    @Test
    void testWriteRepeatElement() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("SEG");
        writer.writeStartElement()
              .writeElementData("R1")
              .writeRepeatElement()
              .writeElementData("R2")
              .writeEndSegment();
        writer.flush();
        assertEquals("SEG*R1^R2~", stream.toString());
    }

    private EDIStreamWriter startRepeatedElementTransaction(ByteArrayOutputStream stream) throws EDIStreamException, EDISchemaException {
        EDIStreamWriter writer = EDIOutputFactory.newFactory().createEDIStreamWriter(stream);
        SchemaFactory schemaFactory = SchemaFactory.newFactory();
        writer.setControlSchema(schemaFactory.getControlSchema(Standards.X12, new String[] { "00501" }));
        writer.setTransactionSchema(schemaFactory.createSchema(getClass().getResource("/x12/EDISchemaRepeatedElement.xml")));
        writer.startInterchange();
        writeHeader(writer);
        write(writer, "GS", "FA", "ReceiverDept", "SenderDept", "20050812", "195335", "1", "X", "005010X230");
        write(writer, "ST", "999", "0001");
        writer.flush();
        stream.reset();
        return writer;
    }

    @Test
    void testWriteRepeatElementValidatesOccurrenceAlone() throws EDIStreamException, EDISchemaException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = startRepeatedElementTransaction(stream);

        // Maximum length is 4: each occurrence is valid, both together are not
        writer.writeStartSegment("REP");
        writer.writeElement("ABC");
        writer.writeRepeatElement()
              .writeElementData("DEF")
              .endElement();
        writer.writeEndSegment();
        writer.flush();

        assertEquals("REP*ABC^DEF~", stream.toString());
    }

    @Test
    void testWriteRepeatElementLongerThanPreviousOccurrence() throws EDIStreamException, EDISchemaException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = startRepeatedElementTransaction(stream);

        writer.writeStartSegment("REP");
        writer.writeStartElement()
              .writeElementData("A")
              .endElement();
        writer.writeRepeatElement()
              .writeElementData("BCD")
              .endElement();
        writer.writeEndSegment();
        writer.flush();

        assertEquals("REP*A^BCD~", stream.toString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testWriteRepeatElementEmptyOccurrence(boolean truncateEmptyElements) throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, truncateEmptyElements);
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();

        // Last repetition empty
        writer.writeStartSegment("SEG");
        writer.writeStartElement()
              .writeElementData("R1")
              .writeRepeatElement()
              .endElement();
        writer.writeElement("E2");
        writer.writeEndSegment();

        // First repetition empty, following an empty element
        writer.writeStartSegment("SEG");
        writer.writeElement("E1");
        writer.writeEmptyElement();
        writer.writeStartElement()
              .writeRepeatElement()
              .writeElementData("R2")
              .endElement();
        writer.writeElement("E4");
        writer.writeEndSegment();

        // First repetition empty, next repetition started after endElement
        writer.writeStartSegment("SEG");
        writer.writeElement("E1");
        writer.writeEmptyElement();
        writer.writeEmptyElement();
        writer.writeRepeatElement()
              .writeElementData("R2")
              .endElement();
        writer.writeElement("E4");
        writer.writeEndSegment();
        writer.flush();

        assertEquals("SEG*R1^*E2~SEG*E1**^R2*E4~SEG*E1**^R2*E4~", stream.toString());
    }

    @Test
    void testWriteEmptyElement() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeEmptyElement();
        writer.writeEmptyElement();
        writer.writeEmptyElement();
        writer.writeEmptyElement();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA****~", writer);
    }

    @Test
    void testWriteEmptyComponent() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA*:::~", writer);
    }

    @Test
    void testWriteEmptyElements_EmptyTruncated() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, true);
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.endElement();
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA~", writer);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void testWriteTradacomsEmptyLeadingElements(boolean truncate) throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, truncate);
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("STX");
        writer.writeStartElement().writeComponent("ANA").writeComponent("1").endElement();
        writer.writeElement("5000000000000");
        writer.writeElement("5010000000000");
        writer.writeElement("070315");
        writer.writeElement("000007");
        writer.writeEndSegment();
        writer.flush();
        stream.reset();

        writer.writeStartSegment("MHD");
        writer.writeEmptyElement();
        writer.writeElement("B");
        writer.writeEndSegment();
        writer.writeStartSegment("MHD");
        writer.writeEmptyElement();
        writer.writeEmptyElement();
        writer.writeElement("C");
        writer.writeEndSegment();
        writer.flush();

        assertEquals("MHD=+B'MHD=++C'", stream.toString());
    }

    @Test
    void testWriteTruncatedElements() throws IllegalStateException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS, true);
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");

        // All components truncated
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.endElement();

        // Components after "LAST" truncated
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeComponent("LAST");
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.endElement();

        // All present
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeComponent("LAST");
        writer.endElement();

        // All present
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeComponent("SECOND");
        writer.writeEmptyComponent();
        writer.writeComponent("LAST");
        writer.endElement();

        writer.writeEmptyElement();
        writer.writeEmptyElement();

        writer.writeElement("LAST");

        // All three elements truncated
        writer.writeEmptyElement();
        writer.writeStartElement();
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.endElement();
        writer.writeEmptyElement();

        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();

        unconfirmedBufferEquals("ISA**:LAST*:::LAST*:SECOND::LAST***LAST~", writer);
    }

    @Test
    void testWriteElementDataCharSequence() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.writeElementData("TEST-ELEMENT");
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA*TEST-ELEMENT~", writer);
    }

    @Test
    void testWriteElementDataCharSequenceIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeStartElement();
        assertThrows(IllegalArgumentException.class, () -> writer.writeElementData("** BAD^ELEMENT **"));
    }

    @Test
    void testWriteElementDataCharArray() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeStartElement();
        writer.writeElementData(new char[] { 'C', 'H', 'A', 'R', 'S' }, 0, 5);
        assertThrows(EDIStreamException.class, writer::writeEndSegment);
        writer.flush();
        unconfirmedBufferEquals("ISA*CHARS~", writer);
    }

    @Test
    void testWriteElementDataCharInvalidBoundaries() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeStartElement();
        assertThrows(IndexOutOfBoundsException.class, () -> writer.writeElementData(new char[] { 'F', 'A' }, -1, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> writer.writeElementData(new char[] { 'F', 'A' }, 2, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> writer.writeElementData(new char[] { 'F', 'A' }, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> writer.writeElementData(new char[] { 'F', 'A' }, 0, -1));
    }

    @Test
    void testWriteElementDataCharArrayIllegal() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeStartElement();
        assertThrows(IllegalArgumentException.class, () -> writer.writeElementData(new char[] { 'C', 'H', '~', 'R', 'S' }, 0, 5));
    }

    @Test
    void testWriteLargeFreeTextElement() throws EDIStreamException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream(8192);
        EDIStreamWriter writer = EDIOutputFactory.newFactory().createEDIStreamWriter(stream);

        // MTX-01 (free text) may contain up to 4096 characters
        char[] buffer = new char[4096];
        Arrays.fill(buffer, 'A');
        String freeText = new String(buffer);

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("MTX");
        writer.writeElement(freeText);
        writer.writeEndSegment();
        writer.flush();

        assertEquals(TEST_HEADER_X12 + "MTX*" + freeText + "~", stream.toString());
    }

    @ParameterizedTest
    @CsvSource({
        "false, false",
        "true, false",
        "true, true"
    })
    void testWriteElementCharArrayRange(boolean validated, boolean formatted) throws EDISchemaException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, formatted);
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        if (validated) {
            writer.setControlSchema(SchemaUtils.getControlSchema("X12", new String[] { "00501" }));
        }
        char[] buffer = "XXPO123YY".toCharArray();

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeElement("PO");
        writer.writeElement(buffer, 2, 7);
        writer.writeElement(buffer, 4, 7);
        writer.writeElement("20260101").writeElement("1200").writeElement("1").writeElement("X").writeElement("005010");
        writer.writeEndSegment();
        writer.flush();

        assertEquals(TEST_HEADER_X12 + "GS*PO*PO123*123*20260101*1200*1*X*005010~", stream.toString());
    }

    @Test
    void testWriteAlphabeticElementPadded() throws EDISchemaException, EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.setControlSchema(SchemaUtils.getControlSchema("X12", new String[] { "00501" }));
        writer.setTransactionSchema(SchemaFactory.newFactory()
                .createSchema(getClass().getResource("/x12/EDISchemaAlphabeticType.xml")));

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeElement("FA").writeElement("Sender").writeElement("ReceiverID");
        writer.writeElement("20050812").writeElement("1953").writeElement("1").writeElement("X").writeElement("005010");
        writer.writeEndSegment();
        writer.writeStartSegment("ST");
        writer.writeElement("850").writeElement("0001");
        writer.writeEndSegment();
        writer.writeStartSegment("ALP");
        writer.writeElement("ABC");   // E3000: min 1, no padding required
        writer.writeElement("AB");    // E3001: min 4, padded with spaces
        writer.writeEndSegment();
        writer.flush();

        assertEquals(TEST_HEADER_X12 + "GS*FA*Sender*ReceiverID*20050812*1953*1*X*005010~ST*850*0001~ALP*ABC*AB  ~", stream.toString());
    }

    @Test
    void testWriteComponentCharArrayRange() throws EDIStreamException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = EDIOutputFactory.newFactory().createEDIStreamWriter(stream);
        char[] buffer = "XXPO123YY".toCharArray();

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("REF");
        writer.writeElement("PO");
        writer.writeStartElement();
        writer.writeComponent(buffer, 2, 4);
        writer.writeComponent(buffer, 4, 7);
        writer.endElement();
        writer.writeEndSegment();
        writer.flush();

        assertEquals(TEST_HEADER_X12 + "REF*PO*PO:123~", stream.toString());
    }

    @Test
    void testWriteBinaryDataInputStream() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        byte[] binary = { '\n', 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, '\t' };
        InputStream binaryStream = new ByteArrayInputStream(binary);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElement();
        writer.writeElementData("8");
        writer.endElement();
        writer.writeStartElementBinary();
        writer.writeBinaryData(binaryStream);
        writer.endElement();
        writer.writeEndSegment();
        writer.flush();
        assertEquals("BIN*8*\n\u0000\u0001\u0002\u0003\u0004\u0005\t~", stream.toString());
    }

    @Test
    void testWriteBinaryDataInputStreamReadIOException() throws Exception {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        InputStream binaryStream = Mockito.mock(InputStream.class);
        IOException ioException = new IOException();
        Mockito.when(binaryStream.read()).thenThrow(ioException);
        writer.startInterchange();
        writeHeader(writer);
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElement();
        writer.writeElementData("4");
        writer.endElement();
        writer.writeStartElementBinary();
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.writeBinaryData(binaryStream));
        assertEquals("Exception reading binary data source for output in segment BIN at position 2, element 2",
                     thrown.getMessage());
        assertSame(ioException, thrown.getCause());
    }

    @Test
    void testWriteBinaryDataInputStreamWriteIOException() throws Exception {
        byte[] binary = { '\n', 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, '\t' };
        InputStream binaryStream = new ByteArrayInputStream(binary);

        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        AtomicBoolean binaryElementStarted = new AtomicBoolean(false);
        IOException ioException = new IOException();
        OutputStream stream = new FilterOutputStream(bytes) {
            @Override
            public void write(int b) throws IOException {
                if (binaryElementStarted.get() && b == 0x00) {
                    // fail on second byte of binary stream
                    throw ioException;
                }
                super.write(b);
            }
        };

        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writeHeader(writer);
        bytes.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElement();
        writer.writeElementData("4");
        writer.endElement();
        writer.writeStartElementBinary();
        binaryElementStarted.set(true);
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> writer.writeBinaryData(binaryStream));
        assertEquals("Exception writing binary element data in segment BIN at position 2, element 2",
                     thrown.getMessage());
        assertSame(ioException, thrown.getCause());
    }

    @Test
    void testWriteBinaryDataByteArray() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        byte[] binary = { '\n', 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, '\t' };
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElement();
        writer.writeElementData("8");
        writer.endElement();
        writer.writeStartElementBinary();
        writer.writeBinaryData(binary, 0, binary.length);
        writer.endElement();
        writer.writeEndSegment();
        writer.flush();
        assertEquals("BIN*8*\n\u0000\u0001\u0002\u0003\u0004\u0005\t~", stream.toString());
    }

    @Test
    void testWriteBinaryDataByteBuffer() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        byte[] binary = { '\n', 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, '\t' };
        ByteBuffer buffer = ByteBuffer.wrap(binary);
        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();
        writer.writeStartSegment("BIN");
        writer.writeStartElement();
        writer.writeElementData("8");
        writer.endElement();
        writer.writeStartElementBinary();
        writer.writeBinaryData(buffer);
        writer.endElement();
        writer.writeEndSegment();
        writer.flush();
        assertEquals("BIN*8*\n\u0000\u0001\u0002\u0003\u0004\u0005\t~", stream.toString());
    }

    @ParameterizedTest
    @CsvSource({
                 "X12 837, /x12/sample837-original.edi, false, true",
                 "X12 with BIN Segment, /x12/sample275_with_HL7_valid_BIN01.edi, false, false",
                 "X12 with Non-ASCII Segment Terminator, /x12/issue109/ts214_ellipses_segterm.edi, false, false",
                 "Basic TRADACOMS, /TRADACOMS/order.edi, false, false",
                 "Basic TRADACOMS 40 Blocked, /TRADACOMS/order-blocked.edi, true, false",
    })
    void testInputEquivalence(String title, String resourceName, boolean blocked, boolean indented) throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        if (blocked) {
            inputFactory.setProperty(EDIInputFactory.EDI_IGNORE_EXTRANEOUS_CHARACTERS, "true");
        }
        final ByteArrayOutputStream readBuffer = new ByteArrayOutputStream(16384);
        final InputStream delegate = getClass().getResourceAsStream(resourceName);

        InputStream source = new InputStream() {
            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    readBuffer.write(value);
                    System.out.write(value);
                    System.out.flush();
                    return value;
                }

                return -1;
            }
        };
        EDIStreamReader rawReader = inputFactory.createEDIStreamReader(source);
        EDIStreamReader reader = inputFactory.createFilteredReader(rawReader, r -> true); // Accept all events
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        writeFromReader(reader, blocked, result);
        final String expected = Stream.of(readBuffer.toString("UTF-8"))
            .map(StaEDITestUtil::normalizeLines)
            .map(exp -> indented ? exp.replaceAll("(?m)^\\s+", "") : exp) // Remove leading spaces in indented examples
            .map(exp -> blocked ? exp.replace("\n", "") : exp)
            .map(String::trim)
            .findFirst()
            .get();
        assertEquals(expected, normalizeLines(result.toString("UTF-8").trim()));
    }

    void writeFromReader(EDIStreamReader reader, boolean blocked, OutputStream result) throws Exception {
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        if (!blocked) {
            outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        }
        EDIStreamWriter writer = null;
        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    for (Map.Entry<String, Character> delim : reader.getDelimiters().entrySet()) {
                        outputFactory.setProperty(delim.getKey(), delim.getValue());
                    }
                    writer = outputFactory.createEDIStreamWriter(result);
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    assertNotNull(writer);
                    writer.endInterchange();
                    break;
                case START_SEGMENT:
                    assertNotNull(writer);
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    assertNotNull(writer);
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    assertNotNull(writer);
                    writer.writeStartElement();
                    composite = true;
                    break;
                case END_COMPOSITE:
                    assertNotNull(writer);
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    assertNotNull(writer);
                    String text = reader.getText();

                    if ("BIN".equals(tag)) {
                        long binaryDataLength = Long.parseLong(text);
                        assertEquals(2768, binaryDataLength);
                        reader.setBinaryDataLength(binaryDataLength);
                    }

                    if (composite) {
                        writer.startComponent();
                        writer.writeElementData(text);
                        writer.endComponent();
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                        } else {
                            writer.writeStartElement();
                        }
                        writer.writeElementData(text);
                        writer.endElement();
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    assertNotNull(writer);
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_TRANSACTION:
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_GROUP:
                case END_TRANSACTION:
                    // Ignored
                    break;
                default:
                    fail("Unexpected event type: " + event);
                    break;
                }
            }
        } finally {
            reader.close();
        }
    }

    @Test
    void testInputEquivalenceEDIFACTA() throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        final ByteArrayOutputStream expected = new ByteArrayOutputStream(16384);
        final InputStream delegate = getClass().getResourceAsStream("/EDIFACT/invoic_d97b_una.edi");
        final char segTerm = '~';
        final char escapeChar = '?';

        InputStream source = new InputStream() {
            boolean unaComplete = false;

            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    if (value == segTerm) {
                        unaComplete = true;
                    }
                    if (value != escapeChar || !unaComplete) {
                        // Filter the escape character after the UNA
                        expected.write(value);
                    }
                    return value;
                }

                return -1;
            }
        };
        EDIStreamReader reader = inputFactory.createEDIStreamReader(source);

        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = null;

        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    for (Map.Entry<String, Character> delim : reader.getDelimiters().entrySet()) {
                        outputFactory.setProperty(delim.getKey(), delim.getValue());
                    }
                    writer = outputFactory.createEDIStreamWriter(result);
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    assertNotNull(writer);
                    writer.endInterchange();
                    break;
                case START_SEGMENT:
                    assertNotNull(writer);
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    assertNotNull(writer);
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    assertNotNull(writer);
                    writer.writeStartElement();
                    composite = true;
                    break;
                case END_COMPOSITE:
                    assertNotNull(writer);
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    assertNotNull(writer);
                    String text = reader.getText();

                    if ("UNA".equals(tag)) {
                        continue;
                    }

                    if (composite) {
                        writer.startComponent();
                        writer.writeElementData(text);
                        writer.endComponent();
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                        } else {
                            writer.writeStartElement();
                        }
                        writer.writeElementData(text);
                        writer.endElement();
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    assertNotNull(writer);
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_TRANSACTION:
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_GROUP:
                case END_TRANSACTION:
                    // Ignored
                    break;
                default:
                    fail("Unexpected event type: " + event);
                    break;
                }
            }
        } finally {
            reader.close();
        }

        assertEquals(normalizeLines(expected.toString().trim()), normalizeLines(result.toString().trim()));
    }

    @Test
    void testInputEquivalenceEDIFACT_IATA_PNRGOV() throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        inputFactory.setProperty(EDIInputFactory.EDI_VALIDATE_CONTROL_CODE_VALUES, false);
        final ByteArrayOutputStream expected = new ByteArrayOutputStream(16384);

        InputStream source = new InputStream() {
            final InputStream delegate;
            {
                delegate = getClass().getResourceAsStream("/EDIFACT/pnrgov.edi");
            }

            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    expected.write(value);
                    return value;
                }

                return -1;
            }
        };
        EDIStreamReader reader = inputFactory.createEDIStreamReader(source);

        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        outputFactory.setProperty(Delimiters.REPETITION, '*');
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = null;

        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    for (Map.Entry<String, Character> delim : reader.getDelimiters().entrySet()) {
                        outputFactory.setProperty(delim.getKey(), delim.getValue());
                    }
                    writer = outputFactory.createEDIStreamWriter(result);
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    assertNotNull(writer);
                    writer.endInterchange();
                    break;
                case START_SEGMENT:
                    assertNotNull(writer);
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    assertNotNull(writer);
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    assertNotNull(writer);
                    writer.writeStartElement();
                    composite = true;
                    break;
                case END_COMPOSITE:
                    assertNotNull(writer);
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    assertNotNull(writer);
                    String text = reader.getText();

                    if ("UNA".equals(tag)) {
                        continue;
                    }

                    if (composite) {
                        writer.startComponent();
                        writer.writeElementData(text);
                        writer.endComponent();
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                        } else {
                            writer.writeStartElement();
                        }
                        writer.writeElementData(text);
                        writer.endElement();
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    assertNotNull(writer);
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_TRANSACTION:
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_GROUP:
                case END_TRANSACTION:
                    // Ignored
                    break;
                default:
                    fail("Unexpected event type: " + event);
                    break;
                }
            }
        } finally {
            reader.close();
        }

        assertEquals(normalizeLines(expected.toString().trim()), normalizeLines(result.toString().trim()));
    }

    @Test
    void testInputEquivalenceEDIFACTB() throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        final ByteArrayOutputStream expected = new ByteArrayOutputStream(16384);

        InputStream source = new InputStream() {
            final InputStream delegate;
            {
                delegate = getClass().getResourceAsStream("/EDIFACT/invoic_d97b.edi");
            }

            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    expected.write(value);
                    return value;
                }

                return -1;
            }
        };
        EDIStreamReader reader = inputFactory.createEDIStreamReader(source);

        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);

        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    writer.endInterchange();
                    break;
                case START_SEGMENT:
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    writer.writeStartElement();
                    composite = true;
                    break;
                case END_COMPOSITE:
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    String text = reader.getText();

                    if (composite) {
                        writer.startComponent();
                        writer.writeElementData(text);
                        writer.endComponent();
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                        } else {
                            writer.writeStartElement();
                        }
                        writer.writeElementData(text);
                        writer.endElement();
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_TRANSACTION:
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_GROUP:
                case END_TRANSACTION:
                    // Ignored
                    break;
                default:
                    fail("Unexpected event type: " + event);
                    break;
                }
            }
        } finally {
            reader.close();
        }

        System.out.println(expected.toString());
        assertEquals(normalizeLines(expected.toString().trim()), normalizeLines(result.toString().trim()));
    }

    @Test
    void testValidatedSegmentTagsExceptionThrown() throws EDISchemaException, EDIStreamException {
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);

        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00501" });
        writer.setControlSchema(control);
        assertSame(control, writer.getControlSchema());

        writer.startInterchange();
        writeHeader(writer);
        EDIValidationException e = assertThrows(EDIValidationException.class, () -> writer.writeStartSegment("ST"));
        assertEquals(EDIStreamEvent.SEGMENT_ERROR, e.getEvent());
        assertEquals(EDIStreamValidationError.LOOP_OCCURS_OVER_MAXIMUM_TIMES, e.getError());
        assertEquals("ST", e.getData().toString());
        assertEquals("ST", e.getLocation().getSegmentTag());
        assertEquals(2, e.getLocation().getSegmentPosition());
    }

    @Test
    void testValidatedSegmentTagsReporterInvoked() throws EDISchemaException, EDIStreamException {
        List<Object> actual = new ArrayList<>();
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        outputFactory.setErrorReporter((error, writer, location, data, typeReference) -> {
            actual.addAll(Arrays.asList(error.getCategory(), error, String.valueOf(location), data, typeReference));
        });
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);

        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00501" });
        writer.setControlSchema(control);
        assertSame(control, writer.getControlSchema());

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("ST");
        assertEquals(5, actual.size());
        assertEquals(EDIStreamEvent.SEGMENT_ERROR, actual.get(0));
        assertEquals(EDIStreamValidationError.LOOP_OCCURS_OVER_MAXIMUM_TIMES, actual.get(1));
        assertEquals("in segment ST at position 2", actual.get(2));
        assertEquals("ST", actual.get(3));
        assertEquals("TRANSACTION", ((EDIReference) actual.get(4)).getReferencedType().getCode());
    }

    @Test
    void testElementValidationReporterInvoked() throws EDISchemaException, EDIStreamException {
        List<List<Object>> actual = new ArrayList<>();
        EDIOutputErrorReporter reporter = (error, writer, location, data, typeReference) -> {
            actual.add(Arrays.asList(error.getCategory(), error, String.valueOf(location), data, typeReference));
        };
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        outputFactory.setErrorReporter(reporter);
        assertSame(reporter, outputFactory.getErrorReporter());

        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);

        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00501" });
        writer.setControlSchema(control);

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        writer.writeElement("AAA");
        assertEquals(2, actual.size());

        List<Object> e1 = actual.get(0);
        assertEquals(5, e1.size());
        assertEquals(EDIStreamEvent.ELEMENT_DATA_ERROR, e1.get(0));
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, e1.get(1));
        assertEquals("in segment GS at position 2, element 1", e1.get(2));
        assertEquals("AAA", e1.get(3));
        assertEquals("479", ((EDIReference) e1.get(4)).getReferencedType().getCode());

        List<Object> e2 = actual.get(1);
        assertEquals(5, e2.size());
        assertEquals(EDIStreamEvent.ELEMENT_DATA_ERROR, e2.get(0));
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, e2.get(1));
        assertEquals("in segment GS at position 2, element 1", e2.get(2));
        assertEquals("AAA", e2.get(3));
        assertEquals("479", ((EDIReference) e2.get(4)).getReferencedType().getCode());
    }

    @Test
    void testElementValidationThrown() throws EDISchemaException, EDIStreamException {
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);

        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00501" });
        writer.setControlSchema(control);

        writer.startInterchange();
        writeHeader(writer);
        writer.writeStartSegment("GS");
        EDIValidationException e = assertThrows(EDIValidationException.class, () -> writer.writeElement("AAA"));

        assertEquals(EDIStreamEvent.ELEMENT_DATA_ERROR, e.getEvent());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, e.getError());
        assertEquals(2, e.getLocation().getSegmentPosition());
        assertEquals(1, e.getLocation().getElementPosition());

        assertNotNull(e = e.getNextException());
        assertEquals(EDIStreamEvent.ELEMENT_DATA_ERROR, e.getEvent());
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, e.getError());
        assertEquals(2, e.getLocation().getSegmentPosition());
        assertEquals(1, e.getLocation().getElementPosition());
    }

    @Test
    void testInputEquivalenceValidatedX12() throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        final ByteArrayOutputStream expected = new ByteArrayOutputStream(16384);
        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00501" });

        SchemaFactory schemaFactory = SchemaFactory.newFactory();
        Schema transaction = schemaFactory.createSchema(getClass().getResource("/x12/EDISchema999.xml"));
        final InputStream delegate = new BufferedInputStream(getClass().getResourceAsStream("/x12/simple999.edi"));

        InputStream source = new InputStream() {
            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    expected.write(value);
                    System.out.write(value);
                    System.out.flush();
                    return value;
                }

                return -1;
            }
        };
        EDIStreamReader reader = inputFactory.createEDIStreamReader(source);

        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = outputFactory.createEDIStreamWriter(result);
        writer.setControlSchema(control);
        writer.setTransactionSchema(transaction);

        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;
        int componentMod = 0;
        int elementMod = 0;

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    writer.endInterchange();
                    break;
                case START_TRANSACTION:
                    reader.setTransactionSchema(transaction);
                    // Continue the loop to avoid segment position comparison for this event type
                    continue;
                case START_SEGMENT:
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    if (reader.getLocation().getElementOccurrence() > 1) {
                        writer.writeRepeatElement();
                    } else {
                        writer.writeStartElement();
                    }
                    composite = true;
                    break;
                case END_COMPOSITE:
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    String text = reader.getText();

                    if (composite) {
                        if (text == null || text.isEmpty()) {
                            writer.writeEmptyComponent();
                        } else {
                            switch (++componentMod % 3) {
                            case 0:
                                writer.startComponent();
                                writer.writeElementData(text);
                                writer.endComponent();
                                break;
                            case 1:
                                writer.writeComponent(text);
                                break;
                            case 2:
                                writer.writeComponent(text.toCharArray(), 0, text.length());
                                break;
                            default:
                                break;
                            }
                        }
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                            writer.writeElementData(text);
                            writer.endElement();
                        } else {
                            if (text == null || text.isEmpty()) {
                                writer.writeEmptyElement();
                            } else {
                                switch (++elementMod % 3) {
                                case 0:
                                    writer.writeStartElement();
                                    writer.writeElementData(text);
                                    writer.endElement();
                                    break;
                                case 1:
                                    writer.writeElement(text);
                                    break;
                                case 2:
                                    writer.writeElement(text.toCharArray(), 0, text.length());
                                    break;
                                default:
                                    break;
                                }
                            }
                        }
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_TRANSACTION:
                case END_GROUP:
                    // Ignore control loops
                    continue;
                case SEGMENT_ERROR:
                case ELEMENT_OCCURRENCE_ERROR:
                case ELEMENT_DATA_ERROR:
                    System.out.println(event + "[" + reader.getErrorType() + "] error " + reader.getLocation().toString());
                    break;
                default:
                    break;
                }

                assertEquals(reader.getLocation().getSegmentPosition(),
                             writer.getLocation().getSegmentPosition(),
                             () -> "Segment position mismatch at " + reader.getLocation());
                assertEquals(reader.getLocation().getElementPosition(),
                             writer.getLocation().getElementPosition(),
                             () -> "Element position mismatch at " + reader.getLocation());
                assertEquals(reader.getLocation().getElementOccurrence(),
                             writer.getLocation().getElementOccurrence(),
                             () -> "Element occurrence mismatch at " + reader.getLocation());
                assertEquals(reader.getLocation().getComponentPosition(),
                             writer.getLocation().getComponentPosition(),
                             () -> "Component position mismatch at " + reader.getLocation());
            }
        } finally {
            reader.close();
        }

        assertEquals(expected.toString().trim(), normalizeLines(result.toString().trim()));
    }

    @Test
    void testInputEquivalenceValidatedMultipleX12() throws Exception {
        EDIInputFactory inputFactory = EDIInputFactory.newFactory();
        final ByteArrayOutputStream expected = new ByteArrayOutputStream(16384);
        Schema control = SchemaUtils.getControlSchema("X12", new String[] { "00401" });

        SchemaFactory schemaFactory = SchemaFactory.newFactory();
        final InputStream delegate = new BufferedInputStream(getClass().getResourceAsStream("/x12/invoice810_po850_dual.edi"));

        InputStream source = new InputStream() {
            @Override
            public int read() throws IOException {
                int value = delegate.read();

                if (value != -1) {
                    expected.write(value);
                    System.out.write(value);
                    System.out.flush();
                    return value;
                }

                return -1;
            }
        };

        EDIStreamReader reader = inputFactory.createEDIStreamReader(source);
        EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
        outputFactory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
        ByteArrayOutputStream result = new ByteArrayOutputStream(16384);
        EDIStreamWriter writer = null;

        EDIStreamEvent event;
        String tag = null;
        boolean composite = false;
        int componentMod = 0;
        int elementMod = 0;
        boolean startTxSegment = false;
        List<String> elements = new ArrayList<>();
        Map<String, Schema> schemas = new HashMap<>();

        try {
            while (reader.hasNext()) {
                event = reader.next();

                switch (event) {
                case START_INTERCHANGE:
                    for (Map.Entry<String, Character> delim : reader.getDelimiters().entrySet()) {
                        outputFactory.setProperty(delim.getKey(), delim.getValue());
                    }
                    writer = outputFactory.createEDIStreamWriter(result);
                    writer.setControlSchema(control);
                    writer.startInterchange();
                    break;
                case END_INTERCHANGE:
                    assertNotNull(writer);
                    writer.endInterchange();
                    break;
                case START_TRANSACTION:
                    startTxSegment = true;
                    elements.clear();
                    // Continue the loop to avoid segment position comparison for this event type
                    continue;
                case START_SEGMENT:
                    assertNotNull(writer);
                    tag = reader.getText();
                    writer.writeStartSegment(tag);
                    break;
                case END_SEGMENT:
                    assertNotNull(writer);
                    if (startTxSegment) {
                        Schema transaction;
                        if (!schemas.containsKey(elements.get(0))) {
                            transaction = schemaFactory.createSchema(getClass().getResource("/x12/EDISchema" + elements.get(0)
                                    + ".xml"));
                            schemas.put(elements.get(0), transaction);
                        } else {
                            transaction = schemas.get(elements.get(0));
                        }

                        reader.setTransactionSchema(transaction);
                        writer.setTransactionSchema(transaction);
                        startTxSegment = false;
                    }
                    writer.writeEndSegment();
                    break;
                case START_COMPOSITE:
                    assertNotNull(writer);
                    if (reader.getLocation().getElementOccurrence() > 1) {
                        writer.writeRepeatElement();
                    } else {
                        writer.writeStartElement();
                    }
                    composite = true;
                    break;
                case END_COMPOSITE:
                    assertNotNull(writer);
                    writer.endElement();
                    composite = false;
                    break;
                case ELEMENT_DATA:
                    assertNotNull(writer);
                    String text = reader.getText();

                    if (startTxSegment) {
                        elements.add(text);
                    }

                    if (composite) {
                        if (text == null || text.isEmpty()) {
                            writer.writeEmptyComponent();
                        } else {
                            switch (++componentMod % 3) {
                            case 0:
                                writer.startComponent();
                                writer.writeElementData(text);
                                writer.endComponent();
                                break;
                            case 1:
                                writer.writeComponent(text);
                                break;
                            case 2:
                                writer.writeComponent(text.toCharArray(), 0, text.length());
                                break;
                            default:
                                break;
                            }
                        }
                    } else {
                        if (reader.getLocation().getElementOccurrence() > 1) {
                            writer.writeRepeatElement();
                            writer.writeElementData(text);
                            writer.endElement();
                        } else {
                            if (text == null || text.isEmpty()) {
                                writer.writeEmptyElement();
                            } else {
                                switch (++elementMod % 3) {
                                case 0:
                                    writer.writeStartElement();
                                    writer.writeElementData(text);
                                    writer.endElement();
                                    break;
                                case 1:
                                    writer.writeElement(text);
                                    break;
                                case 2:
                                    writer.writeElement(text.toCharArray(), 0, text.length());
                                    break;
                                default:
                                    throw new IllegalStateException();
                                }
                            }
                        }
                    }
                    break;
                case ELEMENT_DATA_BINARY:
                    assertNotNull(writer);
                    writer.writeStartElementBinary();
                    writer.writeBinaryData(reader.getBinaryData());
                    writer.endElement();
                    break;
                case START_GROUP:
                case START_LOOP:
                case END_LOOP:
                case END_TRANSACTION:
                case END_GROUP:
                    // Ignore control loops
                    continue;
                case SEGMENT_ERROR:
                case ELEMENT_OCCURRENCE_ERROR:
                case ELEMENT_DATA_ERROR:
                    System.out.println(event + "[" + reader.getErrorType() + "] error " + reader.getLocation().toString());
                    break;
                default:
                    break;
                }

                assertNotNull(writer);
                assertEquals(reader.getLocation().getSegmentPosition(),
                             writer.getLocation().getSegmentPosition(),
                             () -> "Segment position mismatch");
                assertEquals(reader.getLocation().getElementPosition(),
                             writer.getLocation().getElementPosition(),
                             () -> "Element position mismatch");
                assertEquals(reader.getLocation().getElementOccurrence(),
                             writer.getLocation().getElementOccurrence(),
                             () -> "Element occurrence mismatch");
                assertEquals(reader.getLocation().getComponentPosition(),
                             writer.getLocation().getComponentPosition(),
                             () -> "Component position mismatch");
            }
        } finally {
            reader.close();
        }

        assertEquals(expected.toString().trim(), normalizeLines(result.toString().trim()));
    }

    @Test
    void testGetStandardNullDialect() {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(1);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        IllegalStateException thrown = assertThrows(IllegalStateException.class, writer::getStandard);
        assertEquals("standard not accessible", thrown.getMessage());
    }

    @Test
    void testGetStandardX12() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        OutputStream stream = new ByteArrayOutputStream(1);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("ISA");
        assertEquals(EDIStreamConstants.Standards.X12, writer.getStandard());
    }

    @Test
    void testWriteAlternateEncodedElement() throws Exception {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writeHeader(writer);
        writer.flush();
        stream.reset();

        writer.writeStartSegment("SEG");
        writer.writeElement("BÜTTNER")
              .writeEndSegment();
        writer.flush();
        assertEquals("SEG*BÜTTNER~", stream.toString("UTF-8"));
    }

    @Test
    void testGetDelimitersX12Pre00402() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("ZZ").writeElement("ReceiverID     ");
        writer.writeElement("ZZ").writeElement("Sender         ");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("U");
        writer.writeElement("00401");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        writer.writeElement(":");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('~', delimiters.get(Delimiters.SEGMENT));
        assertEquals('*', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL)); // Always '.' for X12
        assertNull(delimiters.get(Delimiters.RELEASE)); // Always null for X12
        assertNull(delimiters.get(Delimiters.REPETITION));
    }

    @Test
    void testGetDelimitersX12BadVersion() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("ZZ").writeElement("ReceiverID     ");
        writer.writeElement("ZZ").writeElement("Sender         ");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("&");
        writer.writeElement("0050X");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        writer.writeElement(":");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('~', delimiters.get(Delimiters.SEGMENT));
        assertEquals('*', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL)); // Always '.' for X12
        assertNull(delimiters.get(Delimiters.RELEASE)); // Always null for X12
        assertNull(delimiters.get(Delimiters.REPETITION));
    }

    @Test
    void testGetDelimitersX12Post00402() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("00").writeElement("          ");
        writer.writeElement("ZZ").writeElement("ReceiverID     ");
        writer.writeElement("ZZ").writeElement("Sender         ");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("&");
        writer.writeElement("00501");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        writer.writeElement(":");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('~', delimiters.get(Delimiters.SEGMENT));
        assertEquals('*', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL)); // Always '.' for X12
        assertNull(delimiters.get(Delimiters.RELEASE)); // Always null for X12
        assertEquals('&', delimiters.get(Delimiters.REPETITION));
    }

    @Test
    void testGetDelimitersEDIFACT_defaults_v4() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        // UNB+UNOA:4+005435656:1+006415160:1+060515:1434+00000000000778'
        writer.writeStartSegment("UNB");

        writer.writeStartElement();
        writer.writeComponent("UNOA");
        writer.writeComponent("4");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("005435656");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("006415160");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("20060515");
        writer.writeComponent("1434");
        writer.endElement();

        writer.writeElement("00000000000778");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('\'', delimiters.get(Delimiters.SEGMENT));
        assertEquals('+', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL));
        assertEquals('?', delimiters.get(Delimiters.RELEASE));
        assertEquals('*', delimiters.get(Delimiters.REPETITION));

        writer.flush();
        assertEquals("UNB+UNOA:4+005435656:1+006415160:1+20060515:1434+00000000000778'",
                     new String(stream.toByteArray()));
    }

    @Test
    void testGetDelimitersEDIFACT_defaults_v3() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        // UNB+UNOA:3+005435656:1+006415160:1+060515:1434+00000000000778'
        writer.writeStartSegment("UNB");

        writer.writeStartElement();
        writer.writeComponent("UNOA");
        writer.writeComponent("3");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("005435656");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("006415160");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("060515");
        writer.writeComponent("1434");
        writer.endElement();

        writer.writeElement("00000000000778");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('\'', delimiters.get(Delimiters.SEGMENT));
        assertEquals('+', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL));
        assertEquals('?', delimiters.get(Delimiters.RELEASE));
        assertFalse(delimiters.containsKey(Delimiters.REPETITION)); // Not introduced until v4

        writer.flush();
        assertEquals("UNB+UNOA:3+005435656:1+006415160:1+060515:1434+00000000000778'",
                     new String(stream.toByteArray()));
    }

    @Test
    void testGetDelimitersEDIFACT_noRelease_v3() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(Delimiters.RELEASE, ' ');
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        // UNB+UNOA:3+005435656:1+006415160:1+060515:1434+00000000000778'
        writer.writeStartSegment("UNB");

        writer.writeStartElement();
        writer.writeComponent("UNOA");
        writer.writeComponent("3");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("005435656");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("006415160");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("060515");
        writer.writeComponent("1434");
        writer.endElement();

        writer.writeElement("00000000000778");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('\'', delimiters.get(Delimiters.SEGMENT));
        assertEquals('+', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL));
        assertFalse(delimiters.containsKey(Delimiters.RELEASE));
        assertFalse(delimiters.containsKey(Delimiters.REPETITION)); // Not introduced until v4

        writer.flush();
        assertEquals("UNA:+.  'UNB+UNOA:3+005435656:1+006415160:1+060515:1434+00000000000778'",
                     new String(stream.toByteArray()));
    }

    @Test
    void testGetDelimitersEDIFACT_customSegment() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        factory.setProperty(Delimiters.SEGMENT, '~');
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        // UNB+UNOA:4+005435656:1+006415160:1+20060515:1434+00000000000778~
        writer.writeStartSegment("UNB");

        writer.writeStartElement();
        writer.writeComponent("UNOA");
        writer.writeComponent("4");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("005435656");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("006415160");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("20060515");
        writer.writeComponent("1434");
        writer.endElement();

        writer.writeElement("00000000000778");
        writer.writeEndSegment();

        Map<String, Character> delimiters = writer.getDelimiters();
        assertEquals('~', delimiters.get(Delimiters.SEGMENT));
        assertEquals('+', delimiters.get(Delimiters.DATA_ELEMENT));
        assertEquals(':', delimiters.get(Delimiters.COMPONENT_ELEMENT));
        assertEquals('.', delimiters.get(Delimiters.DECIMAL));
        assertEquals('?', delimiters.get(Delimiters.RELEASE));
        assertEquals('*', delimiters.get(Delimiters.REPETITION));

        writer.flush();
        assertEquals("UNA:+.?*~UNB+UNOA:4+005435656:1+006415160:1+20060515:1434+00000000000778~",
                     new String(stream.toByteArray()));
    }

    @Test
    void testPrettyPrintDisabledWithNewLineSegmentTerminator() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(Delimiters.SEGMENT, '\n');
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);

        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writeHeader(writer);

        writer.flush();
        String segment = new String(stream.toByteArray());

        assertEquals(106, segment.length());
        assertEquals("\n", segment.substring(105));
    }

    @Test
    void testVersionReleaseEDIFACTHeader() throws EDIStreamException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        writer.startInterchange();
        writer.writeStartSegment("UNA").writeEndSegment();
        // UNB+UNOA:4:::2+005435656:1+006415160:1+060515:1434+00000000000778~
        writer.writeStartSegment("UNB");

        writer.writeStartElement();
        writer.writeComponent("UNOA");
        writer.writeComponent("4");
        writer.writeEmptyComponent();
        writer.writeEmptyComponent();
        writer.writeComponent("2");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("005435656");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("006415160");
        writer.writeComponent("1");
        writer.endElement();

        writer.writeStartElement();
        writer.writeComponent("060515");
        writer.writeComponent("1434");
        writer.endElement();

        writer.writeElement("00000000000778");
        writer.writeEndSegment();

        writer.flush();
        assertEquals("UNA:+.?*'UNB+UNOA:4:::2+005435656:1+006415160:1+060515:1434+00000000000778'",
                     new String(stream.toByteArray()));
    }

    @Test
    void testElementDataPadded() throws EDIStreamException, EDISchemaException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);

        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        Schema control = SchemaFactory.newFactory().getControlSchema("X12", new String[] { "00501" });
        writer.setControlSchema(control);
        writer.startInterchange();

        writer.writeStartSegment("ISA");
        writer.writeElement("00").writeElement(" ");
        writer.writeElement("00").writeElement(" ");
        writer.writeElement("ZZ").writeElement("ReceiverID");
        writer.writeElement("ZZ").writeElement("Sender");
        writer.writeElement("050812");
        writer.writeElement("1953");
        writer.writeElement("^");
        writer.writeElement("00501");
        writer.writeElement("508121953");
        writer.writeElement("0");
        writer.writeElement("P");
        writer.writeElement(":");
        writer.writeEndSegment();
        writer.flush();
        String segment = new String(stream.toByteArray());

        assertEquals(106, segment.length());
        assertEquals(TEST_HEADER_X12, segment);
    }

    @Test
    void testOutputCompositeMissingSyntax() throws Exception {
        final String[] version = { "UNOA", "4", "", "", "02" };
        final String[] now = DateTimeFormatter.ofPattern("yyyyMMdd,HHmm").format(LocalDateTime.now()).split(",");
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);

        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        Schema control = SchemaFactory.newFactory().getControlSchema("EDIFACT", version);
        writer.setControlSchema(control);

        Schema message = SchemaFactory.newFactory().createSchema(getClass().getResource("/EDIFACT/CONTRL-v4r02.xml"));
        writer.setTransactionSchema(message);

        writer.startInterchange();
        write(writer, "UNB", version, "SENDER", "RECEIVER", now, "1");
        write(writer, "UNH", "1", new String[] { "CONTRL", "4", "2", "UN" });
        write(writer, "UCI", "1", "SENDER", "RECEIVER", "7");

        writer.writeStartSegment("UCM").writeElement("1").writeEmptyElement().writeElement("7");
        EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        EDIStreamValidationError error = thrown.getError();
        assertEquals(EDIStreamValidationError.CONDITIONAL_REQUIRED_DATA_ELEMENT_MISSING, error);
    }

    @Test
    void testOutputCompositeTooManyRepetitions() throws Exception {
        final String[] version = { "UNOA", "4", "", "", "02" };
        final String[] now = DateTimeFormatter.ofPattern("yyyyMMdd,HHmm").format(LocalDateTime.now()).split(",");
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(EDIOutputFactory.FORMAT_ELEMENTS, true);

        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

        Schema control = SchemaFactory.newFactory().getControlSchema("EDIFACT", version);
        writer.setControlSchema(control);

        Schema message = SchemaFactory.newFactory().createSchema(getClass().getResource("/EDIFACT/CONTRL-v4r02.xml"));
        writer.setTransactionSchema(message);

        writer.startInterchange();
        write(writer, "UNB", version, "SENDER", "RECEIVER", now, "1");
        write(writer, "UNH", "1", new String[] { "CONTRL", "4", "2", "UN" });
        write(writer, "UCI", "1", "SENDER", "RECEIVER", "7");

        writer.writeStartSegment("UCM")
              .writeElement("1")
              .writeStartElement()
              .writeComponent("BAPLIE")
              .writeComponent("D")
              .writeComponent("95B")
              .writeComponent("UN")
              .endElement();
        writer.writeRepeatElement();
        EDIValidationException thrown = assertThrows(EDIValidationException.class, () -> writer.writeComponent("ANY"));
        EDIStreamValidationError error = thrown.getError();
        assertEquals(EDIStreamValidationError.TOO_MANY_REPETITIONS, error);
    }

    @Test
    void testEscapeCharEscaped() throws EDIStreamException {
        final EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)){
            writer.startInterchange();
            writer.writeStartSegment("UNB")
                .writeStartElement()
                    .writeComponent("UNO1")
                    .writeComponent("1")
                .endElement()
                .writeEmptyElement()
                .writeEmptyElement()
                .writeEmptyElement()
                .writeEmptyElement()
                .writeEndSegment();

            writer.writeStartSegment("ISA")
                  .writeElement("???")
                  .writeEndSegment();

            writer.endInterchange();
        }

        assertEquals("UNB+UNO1:1++++'ISA+??????'", new String(stream.toByteArray()));
    }

    @Test
    void testIncompleteUNB() throws EDIStreamException {
        final EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            writer.startInterchange();
            writer.writeStartSegment("UNA")
                .writeEndSegment();
            writer.writeStartSegment("UNB")
                .writeStartElement()
                    .writeComponent("UNOA")
                    .writeComponent("3")
                .endElement()
                .writeEndSegment();

            writer.writeStartSegment("UNH");
            writer.flush();
        }

        assertEquals("UNA:+.? 'UNB+UNOA:3'UNH", new String(stream.toByteArray()));
    }

    @Test
    void testIncompleteUNBValidated() throws EDIStreamException, EDISchemaException {
        final EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIValidationException thrown = null;

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            Schema schema = SchemaFactory.newFactory().getControlSchema(Standards.EDIFACT, new String[] { "UNOA", "3" });
            writer.setControlSchema(schema);

            writer.startInterchange();
            writer.writeStartSegment("UNA")
                .writeEndSegment();
            writer.writeStartSegment("UNB")
                .writeStartElement()
                    .writeComponent("UNOA")
                    .writeComponent("3")
                .endElement();

            thrown = assertThrows(EDIValidationException.class, writer::writeEndSegment);
        }

        for (int position : Arrays.asList(2, 3, 4, 5)) {
            assertEquals(EDIStreamEvent.ELEMENT_OCCURRENCE_ERROR, thrown.getEvent());
            assertEquals(EDIStreamValidationError.REQUIRED_DATA_ELEMENT_MISSING, thrown.getError());
            assertEquals("UNB", thrown.getLocation().getSegmentTag());
            assertEquals(2, thrown.getLocation().getSegmentPosition());
            assertEquals(position, thrown.getLocation().getElementPosition());
            thrown = thrown.getNextException();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "UNX", "XYB" })
    void testUnexpectedHeaderEDIFACT(String segmentTag) throws EDIStreamException {
        final EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIStreamException thrown = null;

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            writer.startInterchange();
            writer.writeStartSegment("UNA")
                .writeEndSegment();
            thrown = assertThrows(EDIStreamException.class, () -> { // NOSONAR
                // Exception thrown at different positions depending on the segment tag
                writer.writeStartSegment(segmentTag);
                writer.writeEndSegment();
            });
        }

        assertEquals("Failed writing EDIFACT header: Expected UNB segment following UNA but received " + segmentTag, thrown.getMessage());
    }

    private static void writeSegmentWithElement(EDIStreamWriter writer, String tag) throws EDIStreamException {
        writer.writeStartSegment(tag)
            .writeElement("X")
            .writeEndSegment();
    }

    @Test
    void testEndInterchangeReportsPendingInterchangeUsage() throws EDIStreamException, EDISchemaException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            writer.setControlSchema(SchemaFactory.newFactory()
                    .createSchema(getClass().getResource("/x12/EDISchemaSegmentValidation.xml")));
            writer.startInterchange();
            writeHeader(writer);
            // No transaction is written; the required transaction is missing
            writer.writeStartSegment("IEA")
                .writeElement("1")
                .writeElement("508121953")
                .writeEndSegment();

            EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endInterchange);
            assertEquals(EDIStreamValidationError.MANDATORY_SEGMENT_MISSING, thrown.getError());
            assertNull(thrown.getNextException());
        }
    }

    @Test
    void testEndInterchangeReportsPendingTransactionUsage() throws EDIStreamException, EDISchemaException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        SchemaFactory schemaFactory = SchemaFactory.newFactory();

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            writer.setControlSchema(schemaFactory.createSchema(getClass().getResource("/x12/EDISchemaSegmentValidation.xml")));
            writer.setTransactionSchema(schemaFactory.createSchema(getClass().getResource("/x12/EDISchemaSegmentValidationTx.xml")));
            writer.startInterchange();
            writeHeader(writer);
            writeSegmentWithElement(writer, "S01");
            // S12 is required and skipped; the transaction is left open (no trailer is written)
            writeSegmentWithElement(writer, "S11");
            writeSegmentWithElement(writer, "S13");

            EDIValidationException thrown = assertThrows(EDIValidationException.class, writer::endInterchange);
            assertEquals(EDIStreamValidationError.MANDATORY_SEGMENT_MISSING, thrown.getError());
            assertEquals("S12", thrown.getData());
        }
    }

    @Test
    void testMismatchedTrailerControlReferenceThrowsError() throws EDIStreamException, EDISchemaException {
        EDIOutputFactory factory = EDIOutputFactory.newFactory();
        factory.setProperty(Delimiters.SEGMENT, '\n');
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);

        ByteArrayOutputStream stream = new ByteArrayOutputStream(4096);
        EDIValidationException thrown = null;

        try (EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {
            Schema schema = SchemaFactory.newFactory().getControlSchema(Standards.X12, new String[] { "00501" });
            writer.setControlSchema(schema);
            writer.startInterchange();
            writeHeader(writer);
            writer.writeStartSegment("IEA").writeElement("0");

            thrown = assertThrows(EDIValidationException.class, () -> writer.writeElement("123456789"));
        }

        assertEquals(EDIStreamEvent.ELEMENT_DATA_ERROR, thrown.getEvent());
        assertEquals(EDIStreamValidationError.CONTROL_REFERENCE_MISMATCH, thrown.getError());
        assertEquals("IEA", thrown.getLocation().getSegmentTag());
        assertEquals(2, thrown.getLocation().getSegmentPosition());
        assertEquals(2, thrown.getLocation().getElementPosition());
    }

}
