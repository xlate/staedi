package io.xlate.edi.internal.stream.tokenization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CharacterSetTest {

    @Test
    void testGetClassAscii() {
        CharacterSet target = new CharacterSet();
        assertEquals(CharacterClass.ALPHABETIC, target.getClass('Y'));
    }

    @Test
    void testGetClassUTF8() {
        CharacterSet target = new CharacterSet();
        assertEquals(CharacterClass.OTHER, target.getClass('£'));
    }

    @Test
    void testSetClassAscii() {
        CharacterSet target = new CharacterSet();
        target.setClass('\\', CharacterClass.RELEASE_CHARACTER);
        assertTrue(target.isCharacterClass('\\', CharacterClass.RELEASE_CHARACTER));
    }

    @Test
    void testSetClassUTF8() {
        CharacterSet target = new CharacterSet();
        target.setClass('£', CharacterClass.RELEASE_CHARACTER);
        assertTrue(target.isCharacterClass('£', CharacterClass.RELEASE_CHARACTER));
    }

    @Test
    void testGetDelimiterValidClass() {
        CharacterSet target = new CharacterSet();
        target.setClass('`', CharacterClass.ELEMENT_REPEATER);
        assertEquals(CharacterClass.ELEMENT_REPEATER, target.getClass('`'));
    }

    @Test
    void testIsReleaseAscii() {
        CharacterSet target = new CharacterSet();
        target.setClass('\\', CharacterClass.RELEASE_CHARACTER);
        assertEquals(CharacterClass.RELEASE_CHARACTER, target.getClass('\\'));
    }

    @Test
    void testIsReleaseUTF8() {
        CharacterSet target = new CharacterSet();
        assertNotEquals(CharacterClass.RELEASE_CHARACTER, target.getClass('£'));
    }

    @Test
    void testIsValidAscii() {
        assertTrue(new CharacterSet().isValid('A'));
    }

    @Test
    void testIsValidUTF8() {
        assertTrue(new CharacterSet().isValid('ü'));
    }

    @Test
    void testIsAlphabetic() {
        CharacterSet target = new CharacterSet();
        for (char c : "AZaz ".toCharArray()) {
            assertTrue(target.isAlphabetic(c), "Expected alphabetic: " + c);
        }
        for (char c : "09-+.\u0001".toCharArray()) {
            assertFalse(target.isAlphabetic(c), "Expected not alphabetic: " + c);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 0x00E9, 0x00FC, 0x00C9, 0x4E2D, 0x0928, 0x1D400 })
    void testUnclassifiedUnicodeLettersAlphabetic(int codePoint) {
        // Unicode letters (BMP and supplementary) without a specific class
        assertTrue(new CharacterSet().isAlphabetic(codePoint), "Expected alphabetic: " + Integer.toHexString(codePoint));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0x00A9, 0x20AC, 0x00B0, 0x216B, 0x0301, 0x0660 })
    void testUnclassifiedNonLettersNotAlphabetic(int codePoint) {
        // Symbols, letter numbers, combining marks and digits are not letters
        assertFalse(new CharacterSet().isAlphabetic(codePoint), "Expected not alphabetic: " + Integer.toHexString(codePoint));
    }

    @Test
    void testDigitsHaveNumericClass() {
        CharacterSet target = new CharacterSet();
        for (char c : "0123456789".toCharArray()) {
            assertEquals(CharacterClass.NUMERIC, target.getClass(c));
        }
    }

    @Test
    void testIsAlphabeticHonorsReassignedClass() {
        CharacterSet target = new CharacterSet();
        assertTrue(target.isAlphabetic('Y'));
        target.setClass('Y', CharacterClass.OTHER);
        assertFalse(target.isAlphabetic('Y'));
    }

    @Test
    void testSupplementaryLetterIsAlphabetic() {
        CharacterSet target = new CharacterSet();
        assertEquals(CharacterClass.OTHER, target.getClass(0x1D400));
        assertTrue(target.isAlphabetic(0x1D400));
        assertTrue(target.isAlphabetic(0x10000));
    }

    @Test
    void testSupplementarySymbolIsNotAlphabetic() {
        CharacterSet target = new CharacterSet();
        assertFalse(target.isAlphabetic(0x1F600));
    }

    @Test
    void testSupplementaryCharacterIsValid() {
        CharacterSet target = new CharacterSet();
        assertTrue(target.isValid(0x1F600));
        assertTrue(target.isValid(0x10FFFF));
    }

    @Test
    void testSetClassSupplementary() {
        CharacterSet target = new CharacterSet();
        target.setClass(0x1F600, CharacterClass.ELEMENT_DELIMITER);
        assertEquals(CharacterClass.ELEMENT_DELIMITER, target.getClass(0x1F600));
        target.reset();
        assertEquals(CharacterClass.OTHER, target.getClass(0x1F600));
    }
}
