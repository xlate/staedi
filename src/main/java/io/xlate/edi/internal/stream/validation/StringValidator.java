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

        validateLength(dialect, element, value.length(), errors);
        validateCharacters(dialect, value, errors);
    }

    /**
     * Report an error when any character of the value is not valid for this
     * type. Only the first invalid character is reported.
     */
    protected void validateCharacters(Dialect dialect,
                                      CharSequence value,
                                      List<EDIStreamValidationError> errors) {

        CharacterSet characters = dialect.getCharacters();

        for (int i = 0, length = value.length(); i < length; i++) {
            if (!isValidCharacter(characters, value.charAt(i))) {
                errors.add(EDIStreamValidationError.INVALID_CHARACTER_DATA);
                break;
            }
        }
    }

    /**
     * @param characters the character set in use by the stream
     * @param character the character to test
     * @return true when the character is valid for this element type
     */
    abstract boolean isValidCharacter(CharacterSet characters, int character);

    @Override
    void format(Dialect dialect, EDISimpleType element, CharSequence value, StringBuilder result) {
        int length = value.length();

        for (int i = 0; i < length; i++) {
            result.append(value.charAt(i));
        }

        for (long i = length, min = element.getMinLength(); i < min; i++) {
            result.append(' ');
        }
    }
}
