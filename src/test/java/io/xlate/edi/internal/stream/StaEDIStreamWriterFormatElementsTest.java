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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants.Standards;
import io.xlate.edi.stream.EDIStreamException;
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
}
