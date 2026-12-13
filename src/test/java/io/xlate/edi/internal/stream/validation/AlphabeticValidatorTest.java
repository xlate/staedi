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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;
import io.xlate.edi.internal.stream.tokenization.CharacterSet;
import io.xlate.edi.internal.stream.tokenization.Dialect;
import io.xlate.edi.internal.stream.tokenization.DialectFactory;
import io.xlate.edi.internal.stream.tokenization.EDIException;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.stream.EDIStreamValidationError;

class AlphabeticValidatorTest {

    Dialect dialect;
    AlphabeticValidator v;

    @BeforeEach
    void setUp() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet chars = new CharacterSet();
        dialect = DialectFactory.getDialect("UNA", location, chars);
        v = new AlphabeticValidator();
        "UNA=*.?^~UNB*UNOA=3*005435656=1*006415160=1*060515=1434*00000000000778~".chars().forEach(c -> {
            location.incrementOffset(c);
            dialect.appendHeader((char) c);
        });
    }

    private EDISimpleType element(long min, long max) {
        EDISimpleType element = mock(EDISimpleType.class);
        when(element.getMinLength(anyString())).thenCallRealMethod();
        when(element.getMaxLength(anyString())).thenCallRealMethod();
        when(element.getMinLength()).thenReturn(min);
        when(element.getMaxLength()).thenReturn(max);
        return element;
    }

    private List<EDIStreamValidationError> validate(String value, long min, long max) {
        List<EDIStreamValidationError> errors = new ArrayList<>();
        v.validate(dialect, element(min, max), value, errors);
        return errors;
    }

    @Test
    void testLettersAndSpaceAccepted() {
        assertTrue(validate("ABC xyz", 1, 10).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "AB1", "AB-C", "AB\u0001" })
    void testNonAlphabeticCharacterRejected(String value) {
        List<EDIStreamValidationError> errors = validate(value, 1, 10);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testNonAsciiLetterAccepted() {
        // Unicode letters without a specific class are treated as alphabetic
        assertTrue(validate("CAFé", 1, 10).isEmpty());
    }

    @Test
    void testNonAsciiSymbolRejected() {
        List<EDIStreamValidationError> errors = validate("AB©", 1, 10);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testTooLongReported() {
        List<EDIStreamValidationError> errors = validate("ABCDE", 1, 3);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, errors.get(0));
    }

    @Test
    void testFormatPadsToMinimumLength() {
        StringBuilder output = new StringBuilder();
        v.format(dialect, element(4, 8), "AB", output);
        assertEquals("AB  ", output.toString());
    }

    @Test
    void testSupplementaryLetterAccepted() {
        assertTrue(validate("\uD835\uDC00B\uD800\uDC00", 1, 10).isEmpty());
    }

    @Test
    void testSupplementarySymbolRejected() {
        List<EDIStreamValidationError> errors = validate("A\uD83D\uDE00", 1, 10);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testSupplementaryInvalidCharacterReportedOnce() {
        List<EDIStreamValidationError> errors = validate("\uD83D\uDE00A\uD83D\uDE00", 1, 10);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.INVALID_CHARACTER_DATA, errors.get(0));
    }

    @Test
    void testMaxLengthCountsCodePoints() {
        // Three code points, six UTF-16 units
        assertTrue(validate("\uD835\uDC00\uD835\uDC00\uD835\uDC00", 1, 3).isEmpty());

        List<EDIStreamValidationError> errors = validate("\uD835\uDC00\uD835\uDC00\uD835\uDC00\uD835\uDC00", 1, 3);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_LONG, errors.get(0));
    }

    @Test
    void testMinLengthCountsCodePoints() {
        List<EDIStreamValidationError> errors = validate("\uD835\uDC00", 2, 10);
        assertEquals(1, errors.size());
        assertEquals(EDIStreamValidationError.DATA_ELEMENT_TOO_SHORT, errors.get(0));

        assertTrue(validate("\uD835\uDC00\uD835\uDC00", 2, 10).isEmpty());
    }

    @Test
    void testFormatPadsByCodePoint() {
        StringBuilder output = new StringBuilder();
        v.format(dialect, element(4, 8), "\uD835\uDC00B", output);
        assertEquals("\uD835\uDC00B  ", output.toString());
    }

    @Test
    void testFormatNoPaddingForSupplementaryValueAtMinimum() {
        StringBuilder output = new StringBuilder();
        v.format(dialect, element(2, 8), "\uD835\uDC00\uD835\uDC00", output);
        assertEquals("\uD835\uDC00\uD835\uDC00", output.toString());
    }
}
