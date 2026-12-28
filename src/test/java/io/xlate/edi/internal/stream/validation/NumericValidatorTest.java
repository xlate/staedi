package io.xlate.edi.internal.stream.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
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

class NumericValidatorTest implements ValueSetTester {

    Dialect dialect;

    @BeforeEach
    void setUp() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet chars = new CharacterSet();
        dialect = DialectFactory.getDialect("UNA", location, chars);
        "UNA=*.?^~UNB*UNOA=3*005435656=1*006415160=1*060515=1434*00000000000778~".chars().forEach(c -> {
            location.incrementOffset(c);
            dialect.appendHeader((char) c);
        });
    }

    @Test
    void testValidateInvalidNegative() {
        assertEquals(-2, new NumericValidator().validate(dialect, "20-"));
    }

    @Test
    void testValidateValidNegative() {
        assertEquals(2, new NumericValidator().validate(dialect, "-20"));
    }

    @Test
    void testValidateLengthTooShort() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(5L);
        when(element.getMaxLength()).thenReturn(10L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "1234", errors);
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
        when(element.getMaxLength()).thenReturn(10L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "12345678901", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, errors.get(0));
    }

    @Test
    void testValidateInvalidCharacter() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(5L);
        when(element.getMaxLength()).thenReturn(10L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "1234F", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testFormatValueTooLong() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);

        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "123456", output);
        assertHasError(v, dialect, element, output, EDIStreamValidationError.DATA_ELEMENT_TOO_LONG);
    }

    @Test
    void testFormatInvalidCharacterData() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "1234F", output);
        assertHasError(v, dialect, element, output, EDIStreamValidationError.INVALID_CHARACTER_DATA);
    }

    @Test
    void testFormatInvalidCharacterDataPaddedToMinimumOnly() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(4L);
        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "1F", output);
        assertEquals("001F", output.toString());
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, output, errors);
        assertEquals(Collections.singletonList(EDIStreamValidationError.INVALID_CHARACTER_DATA), errors);
    }

    @Test
    void testFormatValidNumber() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(8L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "1234", output);
        assertEquals("1234", output.toString());
    }

    @Test
    void testFormatValidNumberPadded() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(6L);
        when(element.getMaxLength()).thenReturn(8L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "123", output);
        assertEquals("000123", output.toString());
    }

    @Test
    void testFormatNegativeNumberPadded() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(6L);
        when(element.getMaxLength()).thenReturn(8L);
        when(element.getValueSet()).thenReturn(setOf());

        ElementValidator v = new NumericValidator();
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "-123", output);
        assertEquals("-000123", output.toString());

        output.setLength(0);
        v = new DecimalValidator();
        v.format(dialect, element, "-1.5", output);
        assertEquals("-00001.5", output.toString());
    }

    @Test
    void testSupplementaryCharacterCountedOnce() {
        // One digit and one supplementary character: two code points, not three units
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getMinLength()).thenReturn(1L);
        when(element.getMaxLength()).thenReturn(2L);

        List<EDIStreamValidationError> errors = new ArrayList<>();
        new NumericValidator().validate(dialect, element, "1\uD835\uDC00", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }
}
