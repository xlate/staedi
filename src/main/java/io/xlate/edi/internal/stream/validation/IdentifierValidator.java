package io.xlate.edi.internal.stream.validation;

import java.util.List;
import java.util.Set;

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

        validateLength(dialect, element, value.length(), errors);

        Set<String> valueSet = element.getValueSet(dialect.getTransactionVersionString());

        if (!valueSet.isEmpty() && !valueSet.contains(value.toString())) {
            errors.add(EDIStreamValidationError.INVALID_CODE_VALUE);
        } else {
            validateCharacters(dialect, value, errors);
        }
    }
}
