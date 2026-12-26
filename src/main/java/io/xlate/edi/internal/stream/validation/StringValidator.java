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
package io.xlate.edi.internal.stream.validation;

import java.util.List;

import io.xlate.edi.internal.stream.tokenization.CharacterSet;
import io.xlate.edi.internal.stream.tokenization.Dialect;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.stream.EDIStreamValidationError;

/**
 * Base validator for character string element types. Every character of a
 * value must satisfy {@link #isValidCharacter}. Values are formatted by
 * appending characters and padding with spaces to the minimum length.
 */
abstract class StringValidator extends ElementValidator {

    @Override
    void validate(Dialect dialect,
                  EDISimpleType element,
                  CharSequence value,
                  List<EDIStreamValidationError> errors) {

        // One pass counts the code points and checks each one, so a value is
        // scanned once. Errors are reported in the same order as before: the
        // length first, then the first invalid character.
        CharacterSet characters = dialect.getCharacters();
        int length = 0;
        boolean valid = true;

        for (int i = 0, m = value.length(); i < m; length++) {
            int codePoint = Character.codePointAt(value, i);
            if (valid && !isValidCharacter(characters, codePoint)) {
                valid = false;
            }
            i += Character.charCount(codePoint); // NOSONAR - intentionally assign `i` since we're counting code points
        }

        validateLength(dialect, element, length, errors);

        if (!valid) {
            errors.add(EDIStreamValidationError.INVALID_CHARACTER_DATA);
        }
    }

    /**
     * @param characters the character set in use by the stream
     * @param codePoint the code point to test
     * @return true when the character is valid for this element type
     */
    abstract boolean isValidCharacter(CharacterSet characters, int codePoint);

    @Override
    void format(Dialect dialect, EDISimpleType element, CharSequence value, StringBuilder result) {
        result.append(value);

        for (long i = characterLength(value), min = element.getMinLength(dialect.getTransactionVersionString()); i < min; i++) {
            result.append(' ');
        }
    }
}
