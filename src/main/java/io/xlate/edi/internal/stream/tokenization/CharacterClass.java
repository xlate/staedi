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

public enum CharacterClass {

    /*
     * Characters are mapped into these character classes. This allows for a
     * significant reduction in the size of the state transition table.
     *
     * Each class is declared with a flag identifying whether its characters are
     * alphabetic (letters and space) for the purpose of alphabetic (EDIFACT
     * "a") element validation.
     */
    SPACE(ClassSequence.sequence++, true),
    LATIN_A(ClassSequence.sequence++, true),
    LATIN_B(ClassSequence.sequence++, true),
    LATIN_D(ClassSequence.sequence++, true),
    LATIN_E(ClassSequence.sequence++, true),
    LATIN_I(ClassSequence.sequence++, true),
    LATIN_N(ClassSequence.sequence++, true),
    LATIN_S(ClassSequence.sequence++, true),
    LATIN_T(ClassSequence.sequence++, true),
    LATIN_U(ClassSequence.sequence++, true),
    LATIN_X(ClassSequence.sequence++, true),
    LATIN_Z(ClassSequence.sequence++, true),
    ALPHABETIC(ClassSequence.sequence++, true), /* Letters other than the Latin classes above */
    NUMERIC(ClassSequence.sequence++, false), /* Digits 0-9 */
    SEGMENT_DELIMITER(ClassSequence.sequence++, false),
    ELEMENT_DELIMITER(ClassSequence.sequence++, false),
    COMPONENT_DELIMITER(ClassSequence.sequence++, false),
    ELEMENT_REPEATER(ClassSequence.sequence++, false),
    RELEASE_CHARACTER(ClassSequence.sequence++, false),

    WHITESPACE(ClassSequence.sequence++, false), /* Other white space */
    CONTROL(ClassSequence.sequence++, false), /* Control Characters */
    OTHER(ClassSequence.sequence++, false), /* Everything else */
    INVALID(ClassSequence.sequence++, false),
    SEGMENT_TAG_DELIMITER(ClassSequence.sequence++, false) /* Used for TRADACOMS only */;

    private static class ClassSequence {
        static int sequence = 0;
    }

    protected final int code;
    private final boolean alphabetic;

    private CharacterClass(int code, boolean alphabetic) {
        this.code = code;
        this.alphabetic = alphabetic;
    }

    /**
     * @return true when characters of this class are alphabetic (letters or space)
     */
    public boolean isAlphabetic() {
        return alphabetic;
    }
}
