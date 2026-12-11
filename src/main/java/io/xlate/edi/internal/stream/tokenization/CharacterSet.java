/*******************************************************************************
 * Copyright 2017 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 ******************************************************************************/
package io.xlate.edi.internal.stream.tokenization;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

public class CharacterSet {

    private static final CharacterClass _SPACE = CharacterClass.SPACE;
    private static final CharacterClass _LATNA = CharacterClass.LATIN_A;
    private static final CharacterClass _LATNB = CharacterClass.LATIN_B;
    private static final CharacterClass _LATND = CharacterClass.LATIN_D;
    private static final CharacterClass _LATNE = CharacterClass.LATIN_E;
    private static final CharacterClass _LATNI = CharacterClass.LATIN_I;
    private static final CharacterClass _LATNN = CharacterClass.LATIN_N;
    private static final CharacterClass _LATNS = CharacterClass.LATIN_S;
    private static final CharacterClass _LATNT = CharacterClass.LATIN_T;
    private static final CharacterClass _LATNU = CharacterClass.LATIN_U;
    private static final CharacterClass _LATNX = CharacterClass.LATIN_X;
    private static final CharacterClass _LATNZ = CharacterClass.LATIN_Z;
    private static final CharacterClass _ALPHA = CharacterClass.ALPHABETIC;
    private static final CharacterClass _NUMER = CharacterClass.NUMERIC;
    private static final CharacterClass _OTHER = CharacterClass.OTHER;
    private static final CharacterClass _WHITE = CharacterClass.WHITESPACE;
    private static final CharacterClass _CNTRL = CharacterClass.CONTROL;
    private static final CharacterClass _INVLD = CharacterClass.INVALID;

    /*
     * This array maps the 128 ASCII characters into character classes. The
     * remaining Unicode characters should be mapped to _OTHER. Control
     * characters are errors.
     */
    // @formatter:off
    private static final CharacterClass[] prototype = {
        _INVLD, /* 00 NUL   */
        _CNTRL, /* 01 SOH   */
        _CNTRL, /* 02 STX   */
        _CNTRL, /* 03 ETX   */
        _CNTRL, /* 04 EOT   */
        _CNTRL, /* 05 ENQ   */
        _CNTRL, /* 06 ACK   */
        _CNTRL, /* 07 BEL   */
        _INVLD, /* 08 BS    */
        _WHITE, /* 09 HT    */
        _WHITE, /* 0A LF    */
        _WHITE, /* 0B VT    */
        _WHITE, /* 0C FF    */
        _WHITE, /* 0D CR    */
        _INVLD, /* 0E SO    */
        _INVLD, /* 0F SI    */
        _INVLD, /* 10 DLE   */
        _CNTRL, /* 11 DC1   */
        _CNTRL, /* 12 DC2   */
        _CNTRL, /* 13 DC3   */
        _CNTRL, /* 14 DC4   */
        _CNTRL, /* 15 NAK   */
        _CNTRL, /* 16 SYN   */
        _CNTRL, /* 17 ETB   */
        _INVLD, /* 18 CAN   */
        _INVLD, /* 19 EM    */
        _INVLD, /* 1A SUB   */
        _INVLD, /* 1B ESC   */
        _CNTRL, /* 1C FS    */
        _CNTRL, /* 1D GS    */
        _CNTRL, /* 1E RS    */
        _CNTRL, /* 1F US    */
        _SPACE, /* 20 Space */
        _OTHER, /* 21 '!'   */
        _OTHER, /* 22 '"'   */
        _OTHER, /* 23 '#'   */
        _OTHER, /* 24 '$'   */
        _OTHER, /* 25 '%'   */
        _OTHER, /* 26 '&'   */
        _OTHER, /* 27 '''   */
        _OTHER, /* 28 '('   */
        _OTHER, /* 29 ')'   */
        _OTHER, /* 2A '*'   */
        _OTHER, /* 2B '+'   */
        _OTHER, /* 2C ','   */
        _OTHER, /* 2D '-'   */
        _OTHER, /* 2E '.'   */
        _OTHER, /* 2F '/'   */
        _NUMER, /* 30 '0'   */
        _NUMER, /* 31 '1'   */
        _NUMER, /* 32 '2'   */
        _NUMER, /* 33 '3'   */
        _NUMER, /* 34 '4'   */
        _NUMER, /* 35 '5'   */
        _NUMER, /* 36 '6'   */
        _NUMER, /* 37 '7'   */
        _NUMER, /* 38 '8'   */
        _NUMER, /* 39 '9'   */
        _OTHER, /* 3A ':'   */
        _OTHER, /* 3B ';'   */
        _OTHER, /* 3C '<'   */
        _OTHER, /* 3D '='   */
        _OTHER, /* 3E '>'   */
        _OTHER, /* 3F '?'   */
        _OTHER, /* 40 '@'   */
        _LATNA, /* 41 'A'   */
        _LATNB, /* 42 'B'   */
        _ALPHA, /* 43 'C'   */
        _LATND, /* 44 'D'   */
        _LATNE, /* 45 'E'   */
        _ALPHA, /* 46 'F'   */
        _ALPHA, /* 47 'G'   */
        _ALPHA, /* 48 'H'   */
        _LATNI, /* 49 'I'   */
        _ALPHA, /* 4A 'J'   */
        _ALPHA, /* 4B 'K'   */
        _ALPHA, /* 4C 'L'   */
        _ALPHA, /* 4D 'M'   */
        _LATNN, /* 4E 'N'   */
        _ALPHA, /* 4F 'O'   */
        _ALPHA, /* 50 'P'   */
        _ALPHA, /* 51 'Q'   */
        _ALPHA, /* 52 'R'   */
        _LATNS, /* 53 'S'   */
        _LATNT, /* 54 'T'   */
        _LATNU, /* 55 'U'   */
        _ALPHA, /* 56 'V'   */
        _ALPHA, /* 57 'W'   */
        _LATNX, /* 58 'X'   */
        _ALPHA, /* 59 'Y'   */
        _LATNZ, /* 5A 'Z'   */
        _OTHER, /* 5B '['   */
        _OTHER, /* 5C '\'   */
        _OTHER, /* 5D ']'   */
        _OTHER, /* 5E '^'   */
        _OTHER, /* 5F '_'   */
        _OTHER, /* 60 '`'   */
        _ALPHA, /* 61 'a'   */
        _ALPHA, /* 62 'b'   */
        _ALPHA, /* 63 'c'   */
        _ALPHA, /* 64 'd'   */
        _ALPHA, /* 65 'e'   */
        _ALPHA, /* 66 'f'   */
        _ALPHA, /* 67 'g'   */
        _ALPHA, /* 68 'h'   */
        _ALPHA, /* 69 'i'   */
        _ALPHA, /* 6A 'j'   */
        _ALPHA, /* 6B 'k'   */
        _ALPHA, /* 6C 'l'   */
        _ALPHA, /* 6D 'm'   */
        _ALPHA, /* 6E 'n'   */
        _ALPHA, /* 6F 'o'   */
        _ALPHA, /* 70 'p'   */
        _ALPHA, /* 71 'q'   */
        _ALPHA, /* 72 'r'   */
        _ALPHA, /* 73 's'   */
        _ALPHA, /* 74 't'   */
        _ALPHA, /* 75 'u'   */
        _ALPHA, /* 76 'v'   */
        _ALPHA, /* 77 'w'   */
        _ALPHA, /* 78 'x'   */
        _ALPHA, /* 79 'y'   */
        _ALPHA, /* 7A 'z'   */
        _OTHER, /* 7B '{'   */
        _OTHER, /* 7C '|'   */
        _OTHER, /* 7D '}'   */
        _OTHER, /* 7E '~'   */
        _INVLD  /* 7F DEL   */
    };
    // @formatter:on

    private final CharacterClass[] list;
    private final Map<Integer, CharacterClass> auxilary;
    private final boolean extraneousIgnored;

    public CharacterSet() {
        this(false);
    }

    public CharacterSet(boolean extraneousIgnored) {
        this.list = Arrays.copyOf(prototype, prototype.length);
        this.auxilary = new TreeMap<>();
        this.extraneousIgnored = extraneousIgnored;
    }

    public CharacterClass getClass(int character) {
        return (character < list.length) ? list[character] : auxilary.getOrDefault(character, _OTHER);
    }

    public void reset() {
        System.arraycopy(prototype, 0, list, 0, prototype.length);
        auxilary.clear();
    }

    public void setClass(int character, CharacterClass clazz) {
        if (character < list.length) {
            list[character] = clazz;
        } else {
            auxilary.put(character, clazz);
        }
    }

    public boolean isDelimiter(int character) {
        switch (getClass(character)) {
        case ELEMENT_DELIMITER:
        case ELEMENT_REPEATER:
        case SEGMENT_DELIMITER:
        case COMPONENT_DELIMITER:
        case RELEASE_CHARACTER:
            return true;
        default:
            return false;
        }
    }

    public boolean isWhitespace(int character) {
        CharacterClass clazz = getClass(character);

        switch (clazz) {
        case SPACE:
        case WHITESPACE:
            return true;
        default:
            return ignore(clazz);
        }
    }

    public boolean isIgnored(int character) {
        return ignore(getClass(character));
    }

    private boolean ignore(CharacterClass clazz) {
        switch (clazz) {
        case CONTROL:
        case INVALID:
        case WHITESPACE:
            return extraneousIgnored;
        default:
            return false;
        }
    }

    public boolean isCharacterClass(int character, CharacterClass clazz) {
        return getClass(character).equals(clazz);
    }

    public boolean isValidDelimiter(int character) {
        switch (getClass(character)) {
        case CONTROL:
            return !extraneousIgnored;
        case WHITESPACE:
        case OTHER:
            return true;
        default:
            return false;
        }
    }

    /**
     * Returns true when the character's current class is alphabetic, the class
     * set EDIFACT calls alphabetic (<code>a</code>): letters and space. The
     * class of each character is taken from this set, so classes reassigned with
     * {@link #setClass(int, CharacterClass)} are honored.
     *
     * Non-ASCII characters that have no specific class (they fall through to
     * {@link CharacterClass#OTHER}) are alphabetic when they are Unicode letters
     * per {@link Character#isLetter(int)}. ASCII characters use only their class.
     * This is a simplification pending
     * support for the EDIFACT character repertoires: symbols, digits, combining
     * marks and ASCII punctuation are not alphabetic.
     *
     * @param character the character (code point) to test
     * @return true when the character's class is alphabetic
     */
    public boolean isAlphabetic(int character) {
        CharacterClass clazz = getClass(character);

        if (clazz == CharacterClass.OTHER && character > 0x7F) {
            return Character.isLetter(character);
        }

        return clazz.isAlphabetic();
    }

    /**
     * Returns true when the character's current class is neither a control
     * character nor invalid.
     *
     * @param character the character to test
     * @return true when the character is valid
     */
    public boolean isValid(int character) {
        switch (getClass(character)) {
        case CONTROL:
        case INVALID:
            return false;
        default:
            return true;
        }
    }
}
