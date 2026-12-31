package io.xlate.edi.internal.schema.sef;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.xlate.edi.schema.EDISyntaxRule;

/**
 * A segment or composite from a SEF dictionary, including its masks.
 */
class SEFStructure {

    private static final String MASK_SYMBOLS = ".#@!$-&+";

    final String id;
    final SEFRecord source;
    final List<Entry> entries = new ArrayList<>();
    final List<EDISyntaxRule> syntaxRules = new ArrayList<>(2);
    final List<List<MaskEntry>> masks = new ArrayList<>(2);
    /** Elements and components, negative until counted */
    long itemCount = -1;

    static class Entry {
        String id;
        boolean composite;
        char userRequirement;
        int minOccurs;
        int maxOccurs;
        int ordinal;
        int mask;
        /** Lengths changed by the guideline, negative when not changed */
        int minLength = -1;
        int maxLength = -1;
        /** Occurrences for the standard, allowing those of every mask in use */
        int standardMinOccurs;
        int standardMaxOccurs;

        Entry() {
        }

        Entry(Entry other) {
            this.id = other.id;
            this.composite = other.composite;
            this.userRequirement = other.userRequirement;
            this.minOccurs = other.minOccurs;
            this.maxOccurs = other.maxOccurs;
            this.ordinal = other.ordinal;
            this.mask = other.mask;
            this.minLength = other.minLength;
            this.maxLength = other.maxLength;
            this.standardMinOccurs = other.standardMinOccurs;
            this.standardMaxOccurs = other.standardMaxOccurs;
        }

        /**
         * The mandatory requirement of the standard takes precedence over a user
         * requirement of "not used".
         */
        boolean isUsed() {
            return userRequirement != '.' || minOccurs > 0;
        }

        void setLengths(String text, SEFRecord in) {
            String[] limits = text.split(":", -1);
            minLength = readLimit(limits, 0, minLength, in);
            maxLength = readLimit(limits, 1, maxLength, in);
        }

        /**
         * @return a copy of this entry with the changes made by the mask
         */
        Entry withMask(MaskEntry changes) {
            Entry entry = new Entry(this);

            if (changes.requirement != ' ') {
                entry.minOccurs = changes.requirement == 'M' ? 1 : 0;
            }

            entry.userRequirement = changes.getUserRequirement(userRequirement);
            entry.mask = changes.mask > 0 ? changes.mask : mask;
            entry.minLength = readLimit(changes.limits, 0, minLength, null);
            entry.maxLength = readLimit(changes.limits, 1, maxLength, null);
            entry.maxOccurs = readLimit(changes.limits, 2, maxOccurs, null);
            return entry;
        }
    }

    static class MaskEntry {
        static final MaskEntry UNUSED = new MaskEntry();

        char symbol = '#';
        char requirement = ' ';
        int mask = 0;
        /** Minimum length, maximum length, and repeat count, each may be missing or empty */
        String[] limits = {};

        char getUserRequirement(char inherited) {
            switch (symbol) {
            case '.':
                return inherited;
            case '#':
                return '.';
            case '@':
            case '!':
                return '!';
            default:
                // Used, although it may be recommended, not recommended, or dependent
                return ' ';
            }
        }
    }

    SEFStructure(String id, SEFRecord source) {
        this.id = id;
        this.source = source;
    }

    /**
     * Only ordinals that are out of sequence are present in the file.
     */
    void assignOrdinals() {
        int next = 1;

        for (Entry entry : entries) {
            if (entry.ordinal == 0) {
                entry.ordinal = next;
            }
            next = entry.ordinal + 1;
        }
    }

    /**
     * @param number
     *            the number of the mask, starting from one, or zero for none
     * @return the mask, or null when the number is zero. Use
     *         {@link #maskEntry(List, int)} to get its entries.
     */
    List<MaskEntry> getMask(int number, SEFRecord referrer) {
        if (number == 0) {
            return null; // NOSONAR no mask differs from an empty mask
        }

        if (number > masks.size()) {
            throw referrer.error("Reference to mask " + number + ", which is not defined for [" + id + ']');
        }

        return masks.get(number - 1);
    }

    static List<MaskEntry> readMask(SEFRecord in, int size) {
        List<MaskEntry> mask = new ArrayList<>();

        while (in.hasNext() && in.peek() != ',') {
            if (mask.size() == size) {
                throw in.error("Mask has too many entries");
            }
            mask.add(readMaskEntry(in));
        }

        return mask.isEmpty() ? Collections.emptyList() : mask;
    }

    /**
     * Unused entries are omitted from the end of a mask
     */
    static MaskEntry maskEntry(List<MaskEntry> mask, int index) {
        return index < mask.size() ? mask.get(index) : MaskEntry.UNUSED;
    }

    private static MaskEntry readMaskEntry(SEFRecord in) {
        MaskEntry entry = new MaskEntry();

        if (MASK_SYMBOLS.indexOf(in.peek()) < 0) {
            throw in.unexpected();
        }

        entry.symbol = in.next();

        while (in.hasNext() && in.peek() != ',' && MASK_SYMBOLS.indexOf(in.peek()) < 0) {
            switch (in.peek()) {
            case 'M':
            case 'O':
            case 'C':
            case 'X':
                entry.requirement = in.next();
                break;
            case '*':
                in.next();
                entry.mask = in.readNumber();
                break;
            case '[':
                in.next();
                entry.limits = readLimits(in.readUntil("]"), in);
                in.require(']');
                break;
            default:
                throw in.unexpected();
            }
        }

        return entry;
    }

    /**
     * Read min:max:repeat, where each may be omitted
     */
    private static String[] readLimits(String text, SEFRecord in) {
        String[] limits = text.split(":", -1);

        for (int i = 0; i < limits.length; i++) {
            readLimit(limits, i, 0, in);
        }

        return limits;
    }

    private static int readLimit(String[] limits, int index, int defaultValue, SEFRecord in) {
        if (index >= limits.length || limits[index].isEmpty()) {
            return defaultValue;
        }

        if (">1".equals(limits[index])) {
            return SEFRecord.UNLIMITED;
        }

        if (!limits[index].matches("\\d{1,9}")) {
            throw in.error("Invalid length or repeat count [" + limits[index] + ']');
        }

        int limit = Integer.parseInt(limits[index]);
        // A maximum of zero means there is no limit
        return limit == 0 && index > 0 ? SEFRecord.UNLIMITED : limit;
    }
}
