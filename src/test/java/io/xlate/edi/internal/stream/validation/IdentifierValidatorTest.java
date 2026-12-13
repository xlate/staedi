package io.xlate.edi.internal.stream.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class IdentifierValidatorTest implements ValueSetTester {

    Dialect dialect;
    IdentifierValidator v;

    @BeforeEach
    void setUp() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet chars = new CharacterSet();
        dialect = DialectFactory.getDialect("UNA", location, chars);
        v = new IdentifierValidator();
        "UNA=*.?^~UNB*UNOA=3*005435656=1*006415160=1*060515=1434*00000000000778~".chars().forEach(c -> {
            location.incrementOffset(c);
            dialect.appendHeader((char) c);
        });
    }

    @Test
    void testValidateValueNotInSet() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();
        when(element.getValues(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValues()).thenReturn(mapOf("VAL1", "Title1", "VAL2", "Title2"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "TEST", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, errors.get(0));
    }

    @Test
    void testValidateValueNotInSetBadCharacter() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();
        when(element.getValues(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValues()).thenReturn(mapOf("VAL1", "Title1", "VAL2", "Title2"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "VA\u0008X", errors);
        assertEquals(2, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, errors.get(1));
    }

    @Test
    void testValidateAllThreeErrors() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();
        when(element.getValues(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValues()).thenReturn(mapOf("VAL1", "Title1", "VAL2", "Title2"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "A\u0008", errors);
        assertEquals(3, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, errors.get(0));
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(1));
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, errors.get(2));
    }

    @Test
    void testValidateValueNotInSetSupplementary() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();
        when(element.getValues(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValues()).thenReturn(mapOf("VAL1", "Title1", "VAL2", "Title2"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        // Four code points (five UTF-16 units): valid length, valid characters, not in the set.
        v.validate(dialect, element, "\uD835\uDC00BCD", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CODE_VALUE, errors.get(0));
    }

    @Test
    void testValidateValueInSetSupplementary() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValueSet()).thenReturn(setOf("\uD835\uDC00BCD"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "\uD835\uDC00BCD", errors);
        assertEquals(0, errors.size());
    }

    @Test
    void testValidateValueInSetBadCharacter() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(5L);
        when(element.getValueSet()).thenReturn(setOf("VAL1", "VAL\u0008"));
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element, "VAL\u0008", errors);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testFormatValueNotInSet() {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getValueSet(anyString())).thenCallRealMethod();
        when(element.getValues(anyString())).thenCallRealMethod();

        when(element.getMinLength()).thenReturn(4L);
        when(element.getMaxLength()).thenReturn(8L);
        when(element.getValues()).thenReturn(mapOf("VAL1", "Title1", "VAL2", "Title2"));
        StringBuilder output = new StringBuilder();
        v.format(dialect, element, "TESTTEST", output);
        assertHasError(v, dialect, element, output, EDIStreamValidationError.INVALID_CODE_VALUE);
    }
}
