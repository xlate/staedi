package io.xlate.edi.internal.schema.sef;

import javax.xml.stream.Location;

import io.xlate.edi.internal.schema.StaEDISchemaReadException;

/**
 * Position within the text of a single record.
 */
class SEFRecord {

    static final int UNLIMITED = Integer.MAX_VALUE;

    private static final String USER_REQUIREMENTS = ".!$-&";
    private static final String REQUIREMENTS = "MOFCX";

    private final String text;
    private final int line;
    private int position;

    SEFRecord(String text, int line, int position) {
        this.text = text;
        this.line = line;
        this.position = position;
    }

    boolean hasNext() {
        return position < text.length();
    }

    char peek() {
        if (!hasNext()) {
            throw error("Unexpected end of record");
        }
        return text.charAt(position);
    }

    char next() {
        char value = peek();
        position++;
        return value;
    }

    boolean accept(char expected) {
        if (hasNext() && text.charAt(position) == expected) {
            position++;
            return true;
        }
        return false;
    }

    void require(char expected) {
        if (peek() != expected) {
            throw error("Expected '" + expected + "' but found '" + peek() + '\'');
        }
        position++;
    }

    String readUntil(String delimiters) {
        int start = position;
        while (hasNext() && delimiters.indexOf(text.charAt(position)) < 0) {
            position++;
        }
        return text.substring(start, position);
    }

    String readName(String delimiters) {
        String name = readUntil(delimiters);
        if (name.isEmpty()) {
            throw error("Expected an identifier");
        }
        return name;
    }

    String readDigits() {
        int start = position;
        while (hasNext() && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
            position++;
        }
        if (start == position) {
            throw error("Expected a number");
        }
        return text.substring(start, position);
    }

    int readNumber() {
        String digits = readDigits();
        try {
            return Integer.parseInt(digits);
        } catch (@SuppressWarnings("unused") NumberFormatException e) {
            throw error("Number is too large [" + digits + ']');
        }
    }

    int readMaximum() {
        if (accept('>')) {
            require('1');
            return UNLIMITED;
        }
        return readNumber();
    }

    /**
     * @return the symbol for the requirement given by a guideline, or a space
     *         when there is none
     */
    char readUserRequirement() {
        return hasNext() && USER_REQUIREMENTS.indexOf(peek()) > -1 ? next() : ' ';
    }

    /**
     * Read the optional requirement designator of the standard.
     *
     * @return the minimum occurrences
     */
    int readRequirement() {
        if (accept(',')) {
            String requirement = readUntil(",]");

            if (requirement.length() > 1 || !REQUIREMENTS.contains(requirement)) {
                throw error("Unknown requirement designator [" + requirement + ']');
            }

            return "M".equals(requirement) ? 1 : 0;
        }

        return 0;
    }

    StaEDISchemaReadException unexpected() {
        return error("Unexpected character '" + peek() + '\'');
    }

    StaEDISchemaReadException error(String message) {
        return error(message, line, position + 1);
    }

    static StaEDISchemaReadException error(String message, int line, int column) {
        return new StaEDISchemaReadException(message + " at line " + line + ", column " + column,
                                             new RecordLocation(line, column),
                                             null);
    }

    private static class RecordLocation implements Location {
        private final int line;
        private final int column;

        RecordLocation(int line, int column) {
            this.line = line;
            this.column = column;
        }

        @Override
        public int getLineNumber() {
            return line;
        }

        @Override
        public int getColumnNumber() {
            return column;
        }

        @Override
        public int getCharacterOffset() {
            return -1;
        }

        @Override
        public String getPublicId() {
            return null;
        }

        @Override
        public String getSystemId() {
            return null;
        }
    }
}
