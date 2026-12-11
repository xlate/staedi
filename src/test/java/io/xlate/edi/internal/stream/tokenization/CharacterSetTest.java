package io.xlate.edi.internal.stream.tokenization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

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
        for (char c : "09-+.\u0001\u00fc".toCharArray()) {
            assertFalse(target.isAlphabetic(c), "Expected not alphabetic: " + c);
        }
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
}
