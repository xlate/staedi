package io.xlate.edi.internal.schema.sef;

/**
 * An element from the SEF dictionary.
 */
class SEFElement {
    final String typeCode;
    final int minLength;
    final int maxLength;
    /** Lengths for the standard, allowing those of every location in use */
    int standardMinLength;
    int standardMaxLength;

    SEFElement(SEFRecord in) {
        typeCode = in.readName(",");
        in.require(',');
        minLength = in.readNumber();
        in.require(',');
        int maximum = in.readNumber();
        maxLength = maximum == 0 ? SEFRecord.UNLIMITED : maximum;
        standardMinLength = minLength;
        standardMaxLength = maxLength;
    }

    /**
     * Allow the lengths of an entry using this element, negative when the entry
     * has not changed them.
     */
    void allow(int minimum, int maximum) {
        if (minimum > -1) {
            standardMinLength = Math.min(standardMinLength, minimum);
        }
        standardMaxLength = Math.max(standardMaxLength, maximum);
    }
}
