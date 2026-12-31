package io.xlate.edi.internal.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.schema.EDIComplexType;
import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;

/**
 * Small XML schemas that describe very large structures
 */
class SchemaLimitsTest {

    static final String TOO_LARGE = "more than 250000 loops, segments, and elements";
    static final String TOO_DEEP = "nested more than 200 levels deep, or a type contains itself";

    static final String ELEMENT = "<element type='E1'/>";
    static final String COMPOSITE = "<composite type='C1'/>";
    static final String SEGMENT = "<segment type='AAA'/>";
    static final String TRANSACTION = transaction(SEGMENT);

    static String repeat(String value, int count) {
        return String.join("", Collections.nCopies(count, value));
    }

    static String transaction(String content) {
        return "<transaction><sequence>" + content + "</sequence></transaction>";
    }

    static String implementation(String content) {
        return "<implementation><sequence>" + content + "</sequence></implementation>";
    }

    static String segment(String content) {
        return "<segmentType name='AAA'><sequence>" + content + "</sequence></segmentType>";
    }

    static String composite(String name, String content) {
        return "<compositeType name='" + name + "'><sequence>" + content + "</sequence></compositeType>";
    }

    static Schema read(String version, String content) throws EDISchemaException {
        String schema = "<schema xmlns='http://xlate.io/EDISchema/" + version + "'>" + content
                + "<elementType name='E1' number='1' base='string' maxLength='5'/></schema>";
        return SchemaFactory.newFactory()
                .createSchema(new ByteArrayInputStream(schema.getBytes(StandardCharsets.UTF_8)));
    }

    static void assertRejected(String message, String content) {
        assertRejected("v4", message, content);
    }

    static void assertRejected(String version, String message, String content) {
        EDISchemaException thrown = assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> assertThrows(EDISchemaException.class, () -> read(version, content)));
        assertTrue(thrown.getMessage().contains(message), thrown.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "v2", "v3", "v4" })
    void testRepeatedTypesLimited(String version) {
        String content = transaction(repeat(SEGMENT, 100)) + composite("C1", repeat(ELEMENT, 100))
                + segment(repeat(COMPOSITE, 100));
        assertRejected(version, TOO_LARGE, "v2".equals(version) ? content.replace(" type=", " ref=") : content);
    }

    @Test
    void testItemsAtLimit() throws Exception {
        // Exactly 250,000: one transaction, and 501 segments with 498 elements each
        String content = transaction(repeat(SEGMENT, 501)) + segment(repeat(ELEMENT, 498));
        assertEquals(501, read("v4", content).getStandard().getReferences().size());
        // One more: one transaction, and 500 segments with 499 elements each
        assertRejected(TOO_LARGE, transaction(repeat(SEGMENT, 500)) + segment(repeat(ELEMENT, 499)));
    }

    @Test
    void testTypeContainingItselfRejected() {
        assertRejected(TOO_DEEP, TRANSACTION + composite("C1", COMPOSITE) + segment(COMPOSITE));
        assertRejected(TOO_DEEP, TRANSACTION + segment(SEGMENT));
        assertRejected(TOO_DEEP, TRANSACTION + implementation(SEGMENT) + composite("C1", COMPOSITE) + segment(COMPOSITE));
    }

    @Test
    void testUnusedTypeContainingItselfIgnored() throws Exception {
        assertNotNull(read("v4", TRANSACTION + composite("C1", COMPOSITE) + segment(ELEMENT)));
    }

    /**
     * Each type is within the one before it. The transaction, segment, and
     * element are also levels.
     */
    static String nestedTypes(int count, int references) {
        StringBuilder types = new StringBuilder();
        for (int i = 1; i < count; i++) {
            types.append(composite("C" + i, repeat("<composite type='C" + (i + 1) + "'/>", references)));
        }
        return TRANSACTION + segment(COMPOSITE) + types + composite("C" + count, ELEMENT);
    }

    @Test
    void testNestedTypesLimited() throws Exception {
        assertNotNull(read("v4", nestedTypes(197, 1)));
        assertRejected(TOO_DEEP, nestedTypes(198, 1));
        assertRejected(TOO_LARGE, nestedTypes(30, 2));
    }

    @Test
    void testDepthOfSharedTypeLimited() {
        // The size of C1 is known before it is found again at a deeper level
        String content = transaction("<segment type='BBB'/>" + SEGMENT) + segment("<composite type='D1'/>")
                + "<segmentType name='BBB'><sequence>" + COMPOSITE + "</sequence></segmentType>";
        StringBuilder types = new StringBuilder();
        for (int i = 1; i < 100; i++) {
            types.append(composite("C" + i, "<composite type='C" + (i + 1) + "'/>"));
            types.append(composite("D" + i, "<composite type='D" + (i + 1) + "'/>"));
        }
        assertRejected(TOO_DEEP, content + types + composite("C100", ELEMENT) + composite("D100", COMPOSITE));
    }

    @Test
    void testAnyOccurrencesLimited() throws Exception {
        assertRejected(TOO_LARGE, TRANSACTION + segment("<any maxOccurs='2000000000'/>"));
        // Also when the types are not used
        StringBuilder types = new StringBuilder();
        for (int i = 1; i <= 3; i++) {
            types.append(composite("C" + i, "<any maxOccurs='100000'/>"));
        }
        assertRejected(TOO_LARGE, TRANSACTION + segment(ELEMENT) + types);

        Schema schema = read("v4", TRANSACTION + segment("<any maxOccurs='99'/>"));
        assertEquals(99, ((EDIComplexType) schema.getType("AAA")).getReferences().size());
    }

    @Test
    void testImplementationPositionLimited() {
        String format = "<segment type='AAA'><sequence><element position='%d'/></sequence></segment>";
        assertRejected(TOO_LARGE, TRANSACTION + implementation(String.format(format, 2_000_000_000)) + segment(ELEMENT));
        assertRejected("Position 5 does not correspond to an entry in type AAA",
                       TRANSACTION + implementation(String.format(format, 5)) + segment(ELEMENT));
    }

    @Test
    void testDefaultImplementationsLimited() throws Exception {
        String types = composite("C1", repeat(ELEMENT, 50)) + segment(repeat(COMPOSITE, 50));
        assertNotNull(read("v4", TRANSACTION + implementation(repeat(SEGMENT, 10)) + types).getImplementation());
        assertRejected(TOO_LARGE, TRANSACTION + implementation(repeat(SEGMENT, 100)) + types);
    }

    @Test
    void testOpenLoopsLimited() {
        SchemaLimits limits = new SchemaLimits();
        for (int i = 0; i < SchemaLimits.MAX_DEPTH; i++) {
            limits.startLoop();
        }
        limits.endLoop();
        limits.startLoop();
        StaEDISchemaReadException thrown = assertThrows(StaEDISchemaReadException.class, limits::startLoop);
        assertTrue(thrown.getMessage().contains(TOO_DEEP), thrown.getMessage());
    }

    /**
     * Some XML parsers have a lower limit of their own, so only the type of the
     * exception is known.
     */
    @Test
    void testNestedLoopsLimited() {
        StringBuilder standard = new StringBuilder(SEGMENT);
        for (int i = 0; i < 5_000; i++) {
            standard.append("<loop code='L").append(i).append("'><sequence>").append(SEGMENT);
        }
        String end = repeat("</sequence></loop>", 5_000);
        assertRejected("", transaction(standard + end) + segment(ELEMENT));

        String loops = repeat("<loop type='L1' code='L1'><sequence>" + SEGMENT, 5_000) + end;
        assertRejected("", TRANSACTION + implementation(SEGMENT + loops) + segment(ELEMENT));
    }
}
