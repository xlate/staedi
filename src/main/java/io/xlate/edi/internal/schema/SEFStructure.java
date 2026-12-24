package io.xlate.edi.internal.schema;

import java.util.ArrayList;
import java.util.List;

import io.xlate.edi.schema.EDISyntaxRule;

/**
 * A segment or composite from a SEF dictionary, including its masks.
 */
class SEFStructure {

    private static final String MASK_SYMBOLS = ".#@!$-&+";

    final String id;
    final SEFRecord record;
    final List<Entry> entries = new ArrayList<>();
    final List<EDISyntaxRule> syntaxRules = new ArrayList<>(2);
    final List<List<MaskEntry>> masks = new ArrayList<>(2);

    static class Entry {
        String id;
        boolean composite;
        char userRequirement;
        int minOccurs;
        int maxOccurs;
        int ordinal;
        int mask;
        boolean lengthChanged;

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
            this.lengthChanged = other.lengthChanged;
        }
    }

    static class MaskEntry {
        char symbol = '#';
        char requirement = ' ';
        int maxOccurs = 0;
        int mask = 0;
        boolean lengthChanged;
    }

    SEFStructure(String id, SEFRecord record) {
        this.id = id;
        this.record = record;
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
     * @return the mask with an entry for each entry of this structure, or null
     *         when the number is zero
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
        List<MaskEntry> mask = new ArrayList<>(size);

        while (in.hasNext() && in.peek() != ',') {
            if (mask.size() == size) {
                throw in.error("Mask has too many entries");
            }
            mask.add(readMaskEntry(in));
        }

        // Unused entries are omitted from the end of a mask
        while (mask.size() < size) {
            mask.add(new MaskEntry());
        }

        return mask;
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
                readLimits(in.readUntil("]"), entry, in);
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
    private static void readLimits(String text, MaskEntry entry, SEFRecord in) {
        String[] limits = text.split(":", -1);
        entry.lengthChanged = !limits[0].isEmpty() || (limits.length > 1 && !limits[1].isEmpty());

        if (limits.length > 2 && !limits[2].isEmpty()) {
            if (">1".equals(limits[2])) {
                entry.maxOccurs = SEFRecord.UNLIMITED;
            } else if (limits[2].matches("\\d{1,9}")) {
                entry.maxOccurs = Integer.parseInt(limits[2]);
            } else {
                throw in.error("Invalid repeat count [" + limits[2] + ']');
            }
        }
    }
}
