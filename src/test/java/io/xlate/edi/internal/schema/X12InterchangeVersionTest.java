package io.xlate.edi.internal.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamReader;

class X12InterchangeVersionTest {

    @ParameterizedTest
    @ValueSource(strings = { "00704", "00705", "00706", "00800", "00801", "00802", "00803", "00804", "00805", "00806" })
    void testPublishedVersionsAccepted(String version) throws Exception {
        assertEquals(new ArrayList<>(), readErrors(version));
    }

    @ParameterizedTest
    @ValueSource(strings = { "00707", "00899", "0050X" })
    void testUnpublishedVersionsRejected(String version) throws Exception {
        assertEquals(Arrays.asList("INVALID_CODE_VALUE@ISA12"), readErrors(version));
    }

    static List<String> readErrors(String version) throws Exception {
        String data = "ISA*00*          *00*          *ZZ*ReceiverID     *ZZ*Sender         *200711*0100*^*" + version
                + "*000000001*0*T*:~"
                + "IEA*0*000000001~";
        List<String> errors = new ArrayList<>();

        try (EDIStreamReader reader = EDIInputFactory.newFactory()
                .createEDIStreamReader(new ByteArrayInputStream(data.getBytes()))) {
            while (reader.hasNext()) {
                if (reader.next().isError()) {
                    errors.add(reader.getErrorType() + "@" + reader.getLocation().getSegmentTag()
                            + reader.getLocation().getElementPosition());
                }
            }
        }

        return errors;
    }
}
