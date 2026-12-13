package io.xlate.edi.internal.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.BufferOverflowException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;
import io.xlate.edi.stream.EDIStreamValidationError;

/**
 * Reads interchanges whose element data contains supplementary characters
 * (code points above U+FFFF), which are stored as surrogate pairs.
 */
class SupplementaryCharacterTest {

    /** U+1D400 MATHEMATICAL BOLD CAPITAL A: a letter (Lu) */
    static final String BOLD_A = "𝐀";
    /** U+10000 LINEAR B SYLLABLE B008 A: the first supplementary code point (Lo) */
    static final String LINEAR_B = "𐀀";
    /** U+1F600 GRINNING FACE: a symbol (So), not a letter */
    static final String EMOJI = "😀";
    /** U+10FFFF: the last code point */
    static final String LAST_CODE_POINT = "􏿿";

    private static final String ISA_GS_ST = "ISA*00*    ..    *00*    ..    *ZZ*ReceiverID     *ZZ*Sender         *050812*1953*^*00501*508121953*0*P*:~"
            + "GS*FA*Sender*ReceiverID*20050812*1953*1*X*005010~"
            + "ST*850*0001~";

    private static final String TRAILER = "SE*5*0001~GE*1*1~IEA*1*508121953~";

    private static final String UNA = "UNA:+.? '";
    private static final String UNH_UNT_UNZ = "UNH+1+INVOIC:D:93A:UN'UNT+3+1'UNZ+1+1'";

    /**
     * Result of reading an interchange: the text of every element data event,
     * in order, and the validation errors reported.
     */
    static class Read {
        final List<String> data = new ArrayList<>();
        final List<EDIStreamValidationError> errors = new ArrayList<>();
    }

    /** Segment whose data and errors are collected by {@link #read}. */
    static final String ALP = "ALP";
    static final String UNB = "UNB";

    static String x12(String... segments) {
        return ISA_GS_ST + String.join("", segments) + TRAILER;
    }

    /** An EDIFACT interchange with the given UNB segment as its only header segment. */
    static String edifact(String unb) {
        return UNA + unb + UNH_UNT_UNZ;
    }

    static Schema schema() throws EDISchemaException {
        return SchemaFactory.newFactory().createSchema(SupplementaryCharacterTest.class.getResource("/x12/EDISchemaSupplementaryCharacters.xml"));
    }

    /**
     * Read the interchange as UTF-8 bytes, collecting the element data and
     * validation errors of the segments with the given tag. Errors in other
     * segments, such as the control count of the trailer, are not collected.
     *
     * @param edi the interchange text
     * @param segmentTag the tag of the segments to collect
     * @param validate true to apply the ALP segment schema
     */
    static Read read(String edi, String segmentTag, boolean validate) throws EDIStreamException, EDISchemaException {
        EDIInputFactory factory = EDIInputFactory.newFactory();
        EDIStreamReader reader = factory.createEDIStreamReader(
                new ByteArrayInputStream(edi.getBytes(StandardCharsets.UTF_8)));
        Read result = new Read();

        while (reader.hasNext()) {
            switch (reader.next()) {
            case START_TRANSACTION:
                if (validate) {
                    reader.setTransactionSchema(schema());
                }
                break;
            case ELEMENT_DATA:
                if (segmentTag.equals(reader.getLocation().getSegmentTag())) {
                    result.data.add(reader.getText());
                }
                break;
            case SEGMENT_ERROR:
            case ELEMENT_OCCURRENCE_ERROR:
            case ELEMENT_DATA_ERROR:
                if (segmentTag.equals(reader.getLocation().getSegmentTag())) {
                    result.errors.add(reader.getErrorType());
                }
                break;
            default:
                break;
            }
        }

        return result;
    }

    static List<String> data(String... values) {
        return Arrays.asList(values);
    }

    static List<EDIStreamValidationError> errors(EDIStreamValidationError... values) {
        return values.length == 0 ? Collections.<EDIStreamValidationError>emptyList() : Arrays.asList(values);
    }

    /* Character string (an) element: 1 to 3 characters */

    @Test
    void testStringAcceptsSupplementaryCharacterInMiddle() throws Exception {
        Read r = read(x12("ALP*A" + BOLD_A + "B~"), ALP, true);
        assertEquals(data("A" + BOLD_A + "B"), r.data);
        assertEquals(errors(), r.errors);
    }

    @Test
    void testStringAcceptsSupplementarySymbol() throws Exception {
        Read r = read(x12("ALP*" + EMOJI + "~"), ALP, true);
        assertEquals(data(EMOJI), r.data);
        assertEquals(errors(), r.errors);
    }

    @Test
    void testStringMaxLengthCountsCodePoints() throws Exception {
        // Three code points, four UTF-16 units: within the maximum of three
        assertEquals(errors(), read(x12("ALP*A" + BOLD_A + "B~"), ALP, true).errors);
        // Three code points, six UTF-16 units
        assertEquals(errors(), read(x12("ALP*" + BOLD_A + BOLD_A + BOLD_A + "~"), ALP, true).errors);
    }

    @Test
    void testStringTooLongWithSupplementaryCharacters() throws Exception {
        Read r = read(x12("ALP*" + BOLD_A + BOLD_A + BOLD_A + BOLD_A + "~"), ALP, true);
        assertEquals(errors(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG), r.errors);
    }

    @Test
    void testStringMinLengthCountsCodePoints() throws Exception {
        // Element 3 requires two to four characters; one supplementary character is one
        Read tooShort = read(x12("ALP*X*Y*" + BOLD_A + "~"), ALP, true);
        assertEquals(errors(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT), tooShort.errors);

        Read enough = read(x12("ALP*X*Y*" + BOLD_A + BOLD_A + "~"), ALP, true);
        assertEquals(errors(), enough.errors);
    }

    /* Alphabetic (a) element: 1 to 5 characters, letters and space */

    @Test
    void testAlphabeticAcceptsSupplementaryLetter() throws Exception {
        Read r = read(x12("ALP*X*" + BOLD_A + LINEAR_B + "bC~"), ALP, true);
        assertEquals(data("X", BOLD_A + LINEAR_B + "bC"), r.data);
        assertEquals(errors(), r.errors);
    }

    @Test
    void testAlphabeticRejectsSupplementarySymbol() throws Exception {
        Read r = read(x12("ALP*X*A" + EMOJI + "~"), ALP, true);
        assertEquals(errors(EDIStreamValidationError.INVALID_CHARACTER_DATA), r.errors);
    }

    @Test
    void testAlphabeticReportsInvalidCharacterOnce() throws Exception {
        Read r = read(x12("ALP*X*" + EMOJI + "A" + EMOJI + "~"), ALP, true);
        assertEquals(errors(EDIStreamValidationError.INVALID_CHARACTER_DATA), r.errors);
    }

    @Test
    void testAlphabeticMaxLengthCountsCodePoints() throws Exception {
        // Five letters, ten UTF-16 units: within the maximum of five
        assertEquals(errors(), read(x12("ALP*X*" + BOLD_A + BOLD_A + BOLD_A + BOLD_A + BOLD_A + "~"), ALP, true).errors);
        // Six letters
        assertEquals(errors(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG),
                     read(x12("ALP*X*" + BOLD_A + BOLD_A + BOLD_A + BOLD_A + BOLD_A + BOLD_A + "~"), ALP, true).errors);
    }

    /* Positions of supplementary characters in the stream */

    @Test
    void testSupplementaryAtElementBoundaries() throws Exception {
        Read r = read(x12("ALP*" + BOLD_A + "*B" + BOLD_A + "*" + BOLD_A + "~"), ALP, false);
        assertEquals(data(BOLD_A, "B" + BOLD_A, BOLD_A), r.data);
    }

    @Test
    void testSupplementaryInCompositeComponents() throws Exception {
        Read r = read(x12("ALP*" + BOLD_A + ":B:" + BOLD_A + "~"), ALP, false);
        assertEquals(data(BOLD_A, "B", BOLD_A), r.data);
    }

    @Test
    void testSupplementaryInRepeatedElement() throws Exception {
        Read r = read(x12("ALP*" + BOLD_A + "^B" + BOLD_A + "~"), ALP, false);
        assertEquals(data(BOLD_A, "B" + BOLD_A), r.data);
    }

    @Test
    void testSupplementaryNotAffectedByOffsets() throws Exception {
        // A code point is one character, so an element with one supplementary
        // character has the same character offsets as one with one ASCII character.
        List<Long> withPair = elementOffsets(x12("ALP*X*A" + BOLD_A + "B~"));
        List<Long> withAscii = elementOffsets(x12("ALP*X*AXB~"));
        assertEquals(withAscii, withPair);
    }

    static List<Long> elementOffsets(String edi) throws EDIStreamException {
        EDIInputFactory factory = EDIInputFactory.newFactory();
        EDIStreamReader reader = factory.createEDIStreamReader(
                new ByteArrayInputStream(edi.getBytes(StandardCharsets.UTF_8)));
        List<Long> offsets = new ArrayList<>();

        while (reader.hasNext()) {
            if (reader.next() == EDIStreamEvent.ELEMENT_DATA) {
                offsets.add(Long.valueOf(reader.getLocation().getCharacterOffset()));
            }
        }

        return offsets;
    }

    @Test
    void testSupplementaryInSegmentTagIsRejected() throws Exception {
        EDIStreamException thrown = assertThrows(EDIStreamException.class,
                                                 () -> read(x12("AL" + BOLD_A + "*X~"), ALP, false));
        assertFalse(thrown.getCause() instanceof BufferOverflowException,
                    "Supplementary character must not overflow the lexer buffer");
    }

    /* EDIFACT: release character and interchange header. UNB elements are
     * UNOA:3 (sender component 1 and 2), the sender, then the recipient. */

    @Test
    void testReleasedSupplementaryCharacter() throws Exception {
        // The release character escapes the following code point
        Read r = read(edifact("UNB+UNOA:3+A?" + BOLD_A + "B+RECEIVER+200906:1148+1'"), UNB, false);
        assertEquals(data("UNOA", "3", "A" + BOLD_A + "B", "RECEIVER", "200906", "1148", "1"), r.data);
    }

    @Test
    void testReleasedTerminatorAfterSupplementaryCharacter() throws Exception {
        Read r = read(edifact("UNB+UNOA:3+A" + BOLD_A + "?'B+RECEIVER+200906:1148+1'"), UNB, false);
        assertEquals("A" + BOLD_A + "'B", r.data.get(2));
    }

    @Test
    void testSupplementaryInInterchangeHeader() throws Exception {
        Read r = read(edifact("UNB+UNOA:3+" + BOLD_A + "SENDER+RECEIVER+200906:1148+1'"), UNB, false);
        assertEquals(BOLD_A + "SENDER", r.data.get(2));
    }

    @Test
    void testSupplementaryInX12InterchangeHeader() throws Exception {
        // ISA data is read in the header states, where the dialect also records the header text
        String edi = ISA_GS_ST.replace("*ZZ*Sender         *", "*ZZ*" + BOLD_A + "Sender       *") + "ALP*X*Y*Z~" + TRAILER;
        Read r = read(edi, "ISA", false);
        assertTrue(r.data.stream().anyMatch(d -> d.startsWith(BOLD_A + "Sender")), () -> "header data: " + r.data);
    }

    /* Decoding by charset */

    @Test
    void testSupplementaryInUtf16Interchange() throws Exception {
        // UTF-16 encodes the code point as a surrogate pair in one decode step
        String edi = edifact("UNB+UNOA:3+" + BOLD_A + "+RECEIVER+200906:1148+1'");
        EDIInputFactory factory = EDIInputFactory.newFactory();
        EDIStreamReader reader = factory.createEDIStreamReader(
                new ByteArrayInputStream(edi.getBytes(StandardCharsets.UTF_16BE)),
                "UTF-16BE");
        List<String> data = new ArrayList<>();

        while (reader.hasNext()) {
            if (reader.next() == EDIStreamEvent.ELEMENT_DATA && UNB.equals(reader.getLocation().getSegmentTag())) {
                data.add(reader.getText());
            }
        }

        assertEquals(BOLD_A, data.get(2));
    }
}
