package io.xlate.edi.internal.stream.validation;

import java.util.List;
import java.util.logging.Logger;

import io.xlate.edi.schema.EDIControlType;
import io.xlate.edi.schema.EDIElementPosition;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.stream.EDIStreamValidationError;
import io.xlate.edi.stream.Location;

class ControlUsageNode extends UsageNode {

    static final Logger LOGGER = Logger.getLogger(ControlUsageNode.class.getName());

    String referenceValue;
    /** Occurrence of the header element that provided the reference value */
    int referenceOccurrence;
    EDIControlType type;
    int count;

    ControlUsageNode(UsageNode parent, int depth, EDIReference link, int siblingIndex) {
        super(parent, depth, link, siblingIndex);
        type = (EDIControlType) link.getReferencedType();
    }

    @Override
    void reset() {
        super.reset();
        this.referenceValue = null;
        this.count = 0;
    }

    @Override
    void incrementUsage() {
        super.incrementUsage();
        clearValues();
    }

    void clearValues() {
        this.referenceValue = null;
        this.count = 0;
    }

    boolean matchesLocation(int segmentRef, EDIElementPosition position, Location location) {
        return position != null
                && position.matchesLocation(location)
                && type.getReferences().get(segmentRef).getReferencedType().getId().equals(location.getSegmentTag());
    }

    void validateReference(Location location, CharSequence value, List<EDIStreamValidationError> errors) {
        if (referenceValue == null) {
            if (matchesLocation(0, type.getHeaderRefPosition(), location)) {
                this.referenceValue = value.toString();
                this.referenceOccurrence = location.getElementOccurrence();
            }
            return;
        }

        if (matchesLocation(type.getReferences().size() - 1, type.getTrailerRefPosition(), location)
                && !referenceValue.contentEquals(value)) {
            errors.add(EDIStreamValidationError.CONTROL_REFERENCE_MISMATCH);
        }
    }

    /**
     * Clear the reference value if it was provided by the element at the location.
     * A value from an earlier occurrence of the element is kept.
     *
     * @return true when the reference value was cleared
     */
    boolean clearReference(Location location) {
        if (referenceValue != null
                && referenceOccurrence == location.getElementOccurrence()
                && matchesLocation(0, type.getHeaderRefPosition(), location)) {
            this.referenceValue = null;
            return true;
        }
        return false;
    }

    void validateCount(Location location, CharSequence value, List<EDIStreamValidationError> errors) {
        if (matchesLocation(type.getReferences().size() - 1, type.getTrailerCountPosition(), location)
                // Don't bother comparing the actual value if it's not formatted correctly
                && !errors.contains(EDIStreamValidationError.INVALID_CHARACTER_DATA)
                && !countEqualsActual(value)) {
            errors.add(EDIStreamValidationError.CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT);
        }
    }

    /**
     * Check whether the actual number counted matches the count given by the
     * input. Leading zeros are stripped from the input string.
     */
    boolean countEqualsActual(CharSequence value) {
        int i = 0;
        int len = value.length();
        int max = len - 1;

        while (i < max && value.charAt(i) == '0') {
            i++;
        }

        return Integer.toString(count).contentEquals(value.subSequence(i, len));
    }

    EDIType.Type getControlScope() {
        return type.getType();
    }

    int getCount() {
        return count;
    }

    String getReferenceValue() {
        return referenceValue;
    }

    int incrementCount(EDIControlType.Type countType) {
        if (this.type.getCountType() == countType) {
            count++;
            return count;
        }
        return 0;
    }
}
