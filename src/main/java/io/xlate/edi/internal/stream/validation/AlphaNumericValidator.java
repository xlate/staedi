package io.xlate.edi.internal.stream.validation;

import io.xlate.edi.internal.stream.tokenization.CharacterSet;

/**
 * Validates character string elements (<code>an</code>). Any valid character is
 * accepted; enumerated code values are not checked here.
 */
class AlphaNumericValidator extends StringValidator {

    @Override
    boolean isValidCharacter(CharacterSet characters, int character) {
        return characters.isValid(character);
    }
}
