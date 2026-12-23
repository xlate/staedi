package io.xlate.edi.internal.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamReader;

class X12ControlSchema00801Test {

    @ParameterizedTest
    @ValueSource(strings = {
            "ISX*\\",
            "ISX*\\*4",
            "ISX*\\*4*008010",
            "ISX*\\*4*008010*ABCDEFGHIJKLMNO",
            "ISX***008010*ABC" })
    void testSyntaxExtensionValid(String segment) throws Exception {
        assertEquals(new ArrayList<>(), readErrors("00801", segment));
    }

    @Test
    void testIndustryIdentifierRequiresOverridingVersion() throws Exception {
        assertEquals(Arrays.asList("CONDITIONAL_REQUIRED_DATA_ELEMENT_MISSING@ISX3"),
                     readErrors("00801", "ISX*\\*4**ABC"));
    }

    @Test
    void testIndustryIdentifierTooLong() throws Exception {
        assertEquals(Arrays.asList("DATA_ELEMENT_TOO_LONG@ISX4"),
                     readErrors("00801", "ISX*\\*4*008010*ABCDEFGHIJKLMNOP"));
    }

    @Test
    void testOverridingVersionRejectedPriorTo00801() throws Exception {
        assertEquals(new ArrayList<>(), readErrors("00704", "ISX*\\*4"));
        assertEquals(Arrays.asList("TOO_MANY_DATA_ELEMENTS@ISX3", "TOO_MANY_DATA_ELEMENTS@ISX4"),
                     readErrors("00704", "ISX*\\*4*008010*ABC"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "033", "034", "035", "036", "037", "038" })
    void testNoteCodesAddedIn00801(String code) throws Exception {
        String segment = "TA1*000000001*200711*0100*R*" + code;
        assertEquals(new ArrayList<>(), readErrors("00801", segment));

        for (String version : Arrays.asList("00200", "00402", "00704")) {
            assertEquals(Arrays.asList("INVALID_CODE_VALUE@TA15"), readErrors(version, segment), version);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "00200", "00402", "00704", "00801" })
    void testOriginalNoteCodes(String version) throws Exception {
        assertEquals(new ArrayList<>(), readErrors(version, "TA1*000000001*200711*0100*R*032"));
        assertEquals(Arrays.asList("INVALID_CODE_VALUE@TA15"),
                     readErrors(version, "TA1*000000001*200711*0100*R*039"));
    }

    static List<String> readErrors(String version, String segment) throws Exception {
        String isa11 = "00200".equals(version) ? "U" : "^";
        String data = "ISA*00*          *00*          *ZZ*ReceiverID     *ZZ*Sender         *200711*0100*" + isa11 + "*"
                + version + "*000000001*0*T*:~"
                + segment + "~"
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
