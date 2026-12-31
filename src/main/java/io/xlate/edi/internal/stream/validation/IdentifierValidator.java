package io.xlate.edi.internal.stream.validation;

import java.util.List;

import io.xlate.edi.internal.stream.tokenization.Dialect;
import io.xlate.edi.schema.EDISimpleType;
import io.xlate.edi.stream.EDIStreamValidationError;

/**
 * Validates identifier elements. Identifiers are validated like character
 * strings, and when the element defines enumerated code values the value must
 * be one of them. Only identifiers look up code values.
 */
class IdentifierValidator extends AlphaNumericValidator {

    @Override
    void validate(Dialect dialect,
                  EDISimpleType element,
                  CharSequence value,
                  List<EDIStreamValidationError> errors) {

        super.validate(dialect, element, value, errors);
        validateCode(dialect, element, value, errors);
    }
}
