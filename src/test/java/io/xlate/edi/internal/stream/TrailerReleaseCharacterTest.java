package io.xlate.edi.internal.stream;

import static io.xlate.edi.test.StaEDITestUtil.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamReader;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.EDIStreamWriter;

/**
 * Release characters in the segment that ends an interchange (UNZ, IEA, or END).
 */
class TrailerReleaseCharacterTest {

    static final String ISA = "ISA*00*          *00*          *ZZ*SENDER         *ZZ*RECEIVER       *200301*1430*^*%s*%s*0*P*:~";

    final List<EDIStreamValidationError> errors = new ArrayList<>();

    /** Read the interchange, returning the elements of the trailer and collecting any errors. */
    List<String> readTrailer(String input, String trailerTag) throws Exception {
        List<String> elements = new ArrayList<>();
        boolean trailer = false;
        boolean ended = false;

        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(new ByteArrayInputStream(input.getBytes()))) {
            while (reader.hasNext()) {
                switch (reader.next()) {
                case START_SEGMENT:
                    trailer = trailerTag.equals(reader.getText());
                    break;
                case ELEMENT_DATA:
                    if (trailer) {
                        elements.add(reader.getText());
                    }
                    break;
                case SEGMENT_ERROR:
                case ELEMENT_OCCURRENCE_ERROR:
                case ELEMENT_DATA_ERROR:
                    errors.add(reader.getErrorType());
                    break;
                case END_INTERCHANGE:
                    ended = true;
                    break;
                default:
                    break;
                }
            }
        }

        assertTrue(ended, "Interchange was not ended");
        return elements;
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "R?+1, R+1",     // element delimiter
        "?+1, +1",       // at the start of the element
        "R1?+, R1+",     // at the end of the element
        "R?:1, R:1",     // component delimiter
        "R?'1, R'1",     // segment terminator
        "R??1, R?1",     // release character
        "R???+1, R?+1",  // release character, then element delimiter
        "?R1, R1"        // not a delimiter
    })
    void testEDIFACT(String released, String reference) throws Exception {
        String group = "UNG+CONTRL+S+R+200914:1349+1+UN+D:3'UNE+0+1'";
        String input = "UNB+UNOA:3+S+R+200914:1349+" + released + "'" + group + "UNZ+1+" + released + "'";

        assertEquals(Arrays.asList("1", reference), readTrailer(input, "UNZ"));
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    void testTRADACOMS() throws Exception {
        String input = "STX=ANA:1+S+R+200914:134900+R1'END=?=?+?:?'??1'";
        assertEquals(Arrays.asList("=+:'?1"), readTrailer(input, "END"));
    }

    @Test
    void testX12() throws Exception {
        // The fixed-length ISA is not subject to the release character declared by ISX
        String input = String.format(ISA, "00704", "00000001?") + "ISX*?~IEA*0*00000001??~";

        assertEquals(Arrays.asList("0", "00000001?"), readTrailer(input, "IEA"));
        assertFalse(errors.contains(EDIStreamValidationError.CONTROL_REFERENCE_MISMATCH));
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = { "R+1, R?+1", "+1, ?+1", "R'1, R?'1", "R?1, R??1" })
    void testEDIFACTWritten(String reference, String released) throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        EDIStreamWriter writer = EDIOutputFactory.newFactory().createEDIStreamWriter(stream);
        writer.startInterchange();
        writer.writeStartSegment("UNB");
        writer.writeStartElement().writeComponent("UNOA").writeComponent("3").endElement();
        writer.writeElement("S").writeElement("R");
        writer.writeStartElement().writeComponent("200914").writeComponent("1349").endElement();
        writer.writeElement(reference).writeEndSegment();
        write(writer, "UNZ", "0", reference);
        writer.endInterchange();
        writer.close();

        assertEquals("UNB+UNOA:3+S+R+200914:1349+" + released + "'UNZ+0+" + released + "'", stream.toString());
    }

    @Test
    void testX12Written() throws Exception {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        EDIStreamWriter writer = EDIOutputFactory.newFactory().createEDIStreamWriter(stream);
        writer.startInterchange();
        write(writer, "ISA", "00", "          ", "00", "          ", "ZZ", "SENDER         ", "ZZ", "RECEIVER       ",
              "200301", "1430", "^", "00704", "00000001?", "0", "P", ":");
        write(writer, "ISX", "?");
        write(writer, "IEA", "0", "00000001?");
        writer.endInterchange();
        writer.close();

        assertEquals(String.format(ISA, "00704", "00000001?") + "ISX*?~IEA*0*00000001??~", stream.toString());
    }
}
