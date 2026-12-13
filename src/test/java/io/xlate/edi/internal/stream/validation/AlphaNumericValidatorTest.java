package io.xlate.edi.internal.stream.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;
import io.xlate.edi.internal.stream.tokenization.CharacterSet;
import io.xlate.edi.internal.stream.tokenization.Dialect;
import io.xlate.edi.internal.stream.tokenization.DialectFactory;
import io.xlate.edi.internal.stream.tokenization.EDIException;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.stream.EDIStreamValidationError;

class AlphaNumericValidatorTest implements ValueSetTester {

    Dialect dialect;
    AlphaNumericValidator v;

    @BeforeEach
    void setUp() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet chars = new CharacterSet();
        dialect = DialectFactory.getDialect("UNA", location, chars);
        v = new AlphaNumericValidator();
        "UNA=*.?^~UNB*UNOA=3*005435656=1*006415160=1*060515=1434*00000000000778~".chars().forEach(c -> {
            location.incrementOffset(c);
            dialect.appendHeader((char) c);
        });
    }

    @Test
    void testValidateLengthTooShort() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(5L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValueSet()).thenReturn(setOf());
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "TEST", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, errors.get(0));
    }

    @Test
    void testValidateLengthTooLong() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(5L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValueSet()).thenReturn(setOf());
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "TESTTEST", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, errors.get(0));
    }

    @Test
    void testFormatValueTooLong() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "TESTTEST", output);
        assertHasError(v, dialect, element, output, EDIStreamValidationError.DATA_ELEMENT_TOO_LONG);
    }

    @Test
    void testFormatInvalidCharacterData() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(4L);
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "TES\u0008", output);
        assertHasError(v, dialect, element, output, EDIStreamValidationError.INVALID_CHARACTER_DATA);
    }

    @Test
    void testFormatValidValuePaddedLength() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(10L);
        when(element.getMaxLength()).thenReturn(10L);
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "TEST", output);
        assertEquals("TEST      ", output.toString());
    }

    @Test
    void testSupplementaryCharactersAccepted() {
        StringBuilder value = new StringBuilder("A\uD835\uDC00\uD83D\uDE00\uDBFF\uDFFF");
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element(1, 10), value, errors);
        assertTrue(errors.isEmpty());
    }

    @Test
    void testMaxLengthCountsCodePoints() {
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element(1, 3), "A\uD835\uDC00B", errors);
        assertTrue(errors.isEmpty());

        errors.clear();
        v.validate(dialect, element(1, 3), "\uD835\uDC00\uD835\uDC00\uD835\uDC00\uD835\uDC00", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, errors.get(0));
    }

    @Test
    void testFormatPadsByCodePoint() {
        StringBuilder output = new StringBuilder();
        v.format(dialect, element(4, 8), "\uD835\uDC00B", output);
        assertEquals("\uD835\uDC00B  ", output.toString());
    }

    private EDISimpleType element(long min, long max) {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getMinLength()).thenReturn(min);
        when(element.getMaxLength()).thenReturn(max);
        return element;
    }
}
