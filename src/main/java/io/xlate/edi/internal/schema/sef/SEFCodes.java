package io.xlate.edi.internal.schema.sef;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The dictionary codes of an element and the code sets made from them for use
 * at specific locations.
 */
class SEFCodes {

    static final int MAX_CODES = 100_000;

    private final SEFRecord in;
    private final SEFLimits limits;
    /** Codes in the dictionary; each partition has the codes of the next part of a value */
    private final List<Set<String>> dictionary;
    /** Values made from the dictionary, shared by every location without a code set */
    private final Map<String, String> dictionaryValues;
    private final Map<String, String> standardValues;
    private final Map<String, Map<String, String>> attached = new HashMap<>();

    /**
     * @param in
     *            record from the .CODES section, or null when there is none
     * @param transactionSet
     *            the code sets attached to other transaction sets are ignored
     * @param limits
     *            shared by the codes of every element
     */
    SEFCodes(SEFRecord in, String transactionSet, SEFLimits limits) {
        this.in = in;
        this.limits = limits;

        if (in == null) {
            this.dictionary = Collections.emptyList();
            this.dictionaryValues = Collections.emptyMap();
            this.standardValues = Collections.emptyMap();
            return;
        }

        this.dictionary = new ArrayList<>();

        for (String partition : in.readUntil("%").split("\\|")) {
            dictionary.add(new LinkedHashSet<>(expand(partition)));
        }

        this.dictionaryValues = toValues(dictionary);

        if (in.accept('%')) {
            readCodeSets(transactionSet);
        }

        this.standardValues = mergeStandard();
    }

    private Map<String, String> mergeStandard() {
        if (dictionaryValues.isEmpty() || attached.values().stream().anyMatch(Map::isEmpty)) {
            // Any value is allowed in at least one location; the implementation validates the others
            return Collections.emptyMap();
        }

        if (attached.isEmpty()) {
            return dictionaryValues;
        }

        // Include codes added by the guideline, which the dictionary does not have
        final Map<String, String> values = new LinkedHashMap<>(dictionaryValues);
        // Locations may share a code set
        final Set<Map<String, String>> codeSets = Collections.newSetFromMap(new IdentityHashMap<>());
        codeSets.addAll(attached.values());
        codeSets.forEach(values::putAll);
        return values;
    }

    /**
     * @return true when codes are given by the dictionary or for any location
     */
    boolean hasCodes() {
        return dictionary.stream().anyMatch(codes -> !codes.isEmpty())
                || attached.values().stream().anyMatch(codes -> !codes.isEmpty());
    }

    /**
     * Codes to be accepted by the standard, empty when any value is allowed.
     */
    Map<String, String> getStandardValues() {
        return standardValues;
    }

    /**
     * Get the codes for the first of the locations having a code set, or those
     * of the dictionary when there are none.
     */
    Map<String, String> getValues(String... locations) {
        for (String location : locations) {
            if (attached.containsKey(location)) {
                return attached.get(location);
            }
        }

        return dictionaryValues;
    }

    boolean isAttached(String... locations) {
        for (String location : locations) {
            if (attached.containsKey(location)) {
                return true;
            }
        }

        return false;
    }

    private void readCodeSets(String transactionSet) {
        final List<List<Set<String>>> codeSets = new ArrayList<>();

        while (in.hasNext()) {
            in.require('[');
            List<Set<String>> codeSet = readCodeSet(in.readUntil("]"), codeSets);
            in.require(']');
            codeSets.add(codeSet);
            Map<String, String> values = null;

            while (in.accept('+')) {
                String location = in.readUntil("+[");

                if (location.startsWith("/") || location.startsWith(transactionSet + '/')) {
                    values = values != null ? values : toValues(codeSet);
                    attached.put(location, values);
                }
            }
        }
    }

    private List<Set<String>> readCodeSet(String text, List<List<Set<String>>> previous) {
        List<Set<String>> codeSet = new ArrayList<>();
        List<Set<String>> source = dictionary;

        if (text.startsWith("(")) {
            text = text.substring(text.indexOf(')') + 1);
        }

        final boolean refersBack = text.startsWith("#");

        if (refersBack) {
            String number = text.split("[,|{]", 2)[0];

            if (!number.matches("#\\d{1,5}") || !isDefined(Integer.parseInt(number.substring(1)), previous)) {
                throw in.error("Invalid reference to code set [" + number + ']');
            }

            source = previous.get(Integer.parseInt(number.substring(1)) - 1);
            text = text.substring(number.length());
            // Without partitions, the changes are separated from the number by a comma
            if (!text.isEmpty() && text.charAt(0) != '{') {
                text = text.substring(1);
            }
        }

        String[] parts = text.split("\\|", -1);

        for (int i = 0; i < Math.max(parts.length, refersBack ? source.size() : 0); i++) {
            Set<String> base = i < source.size() ? source.get(i) : Collections.emptySet();
            codeSet.add(readPart(i < parts.length ? parts[i] : "", base, refersBack));
        }

        return codeSet;
    }

    private static boolean isDefined(int number, List<List<Set<String>>> previous) {
        return number > 0 && number <= previous.size();
    }

    private Set<String> readPart(String text, Set<String> source, boolean refersBack) {
        final int localStart = text.indexOf('{');
        final String codes = localStart < 0 ? text : text.substring(0, localStart);
        final Set<String> result = new LinkedHashSet<>();

        if (refersBack || codes.startsWith("*") || codes.startsWith("-")) {
            limits.addCodes(source, in);
            result.addAll(source);
        }

        if (codes.startsWith("-")) {
            result.removeAll(expand(codes.substring(1)));
        } else if (!codes.startsWith("*")) {
            result.addAll(expand(codes));
        }

        if (localStart > -1) {
            // Codes that are not in the dictionary
            int localEnd = text.indexOf('}', localStart);

            if (localEnd < 0) {
                throw in.error("Expected '}' in code set");
            }

            result.addAll(expand(text.substring(localStart + 1, localEnd)));
        }

        return result;
    }

    /**
     * Combine the codes of each partition to form complete values, where the
     * later parts of a value may be omitted.
     */
    private Map<String, String> toValues(List<Set<String>> partitions) {
        Map<String, String> values = new LinkedHashMap<>();
        Collection<String> prefixes = Collections.singletonList("");

        for (Set<String> partition : partitions) {
            if ((long) prefixes.size() * partition.size() > MAX_CODES) {
                throw in.error("Too many code values");
            }

            List<String> combined = new ArrayList<>(prefixes.size() * partition.size());

            for (String prefix : prefixes) {
                for (String code : partition) {
                    limits.addCode(prefix.length() + code.length(), in);
                    combined.add(prefix + code);
                }
            }

            combined.forEach(code -> values.put(code, null));
            prefixes = combined;
        }

        return values;
    }

    private List<String> expand(String list) {
        List<String> codes = new ArrayList<>();

        for (String entry : list.split(",")) {
            int separator = entry.indexOf(':');

            if (separator < 0) {
                if (!entry.isEmpty()) {
                    limits.addCode(entry.length(), in);
                    codes.add(entry);
                }
            } else {
                expandRange(entry, entry.substring(0, separator), entry.substring(separator + 1), codes);
            }
        }

        return codes;
    }

    private void expandRange(String entry, String first, String last, List<String> codes) {
        if (first.isEmpty() || first.length() != last.length()) {
            throw in.error("Invalid code range [" + entry + ']');
        }

        String code = first;
        limits.addCode(code.length(), in);
        codes.add(code);

        while (!code.equals(last)) {
            code = nextCode(code);

            if (code == null || codes.size() >= MAX_CODES) {
                throw in.error("Invalid code range [" + entry + ']');
            }

            limits.addCode(code.length(), in);
            codes.add(code);
        }
    }

    /**
     * Increment a code of digits and upper case letters, e.g. A9 is followed by
     * B0, or return null when there is no following code of the same length.
     */
    private static String nextCode(String code) {
        char[] next = code.toCharArray();

        for (int i = next.length - 1; i >= 0; i--) {
            if (next[i] == '9') {
                next[i] = '0';
            } else if (next[i] == 'Z') {
                next[i] = 'A';
            } else {
                next[i]++;
                return new String(next);
            }
        }

        return null;
    }
}
