/*******************************************************************************
 * Copyright 2017 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 ******************************************************************************/
package io.xlate.edi.internal.stream.tokenization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;

class EDIFACTDialectTest {

    @Test
    void testEDIFACTADialect() throws EDIException {
        Dialect edifact = DialectFactory.getDialect("UNA".toCharArray(), 0, 3, null, new CharacterSet());
        assertTrue(edifact instanceof EDIFACTDialect, "Incorrect type");
    }

    @Test
    void testEDIFACTBDialect() throws EDIException {
        Dialect edifact = DialectFactory.getDialect("UNB".toCharArray(), 0, 3, null, new CharacterSet());
        assertTrue(edifact instanceof EDIFACTDialect, "Incorrect type");
    }

    @Test
    void testGetEnvelopeTagA() throws EDIException {
        Dialect edifact = DialectFactory.getDialect("UNA".toCharArray(), 0, 3, null, new CharacterSet());
        assertEquals("UNA", edifact.getHeaderTag(), "Incorrect header tag");
    }

    @Test
    void testGetEnvelopeTagB() throws EDIException {
        Dialect edifact = DialectFactory.getDialect("UNB".toCharArray(), 0, 3, null, new CharacterSet());
        assertEquals("UNB", edifact.getHeaderTag(), "Incorrect header tag");
    }

    @Test
    void testGetVersionA() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+. *'UNB+UNOA:1+111111111:1+222222222:1+200726:1455+1'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });
        assertNotNull(edifact.getServiceAdviceLocation());
        edifact.initialize();
        assertArrayEquals(new String[] { "UNOA", "1" }, edifact.getVersion(), "Invalid version");
    }

    @Test
    void testGetVersionB() throws EDIException {
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNB".toCharArray(), 0, 3, null, characters);
        edifact.header = new StringBuilder("UNB+UNOA:1+005435656:1+006415160:1+060515:1434+00000000000778'");
        edifact.initialize();
        assertArrayEquals(new String[] { "UNOA", "1" }, edifact.getVersion(), "Invalid version");
    }

    @Test
    void testBlankReleaseCharPreVersion4() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+. *'UNB+UNOA:1+111111111:1+222222222:1+200726:1455+1'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });

        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.initialize());
        assertEquals('\'', edifact.getSegmentTerminator());
        assertEquals('+', edifact.getDataElementSeparator());
        assertEquals(':', edifact.getComponentElementSeparator());
        assertEquals('.', edifact.getDecimalMark());
        assertEquals('\0', edifact.getRepetitionSeparator());
        assertEquals('\0', edifact.getReleaseIndicator());
    }

    @Test
    void testBlankReleaseCharVersion4() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+. *'UNB+UNOA:4+111111111:1+222222222:1+200726:1455+1'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });

        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.initialize());
        assertEquals('\'', edifact.getSegmentTerminator());
        assertEquals('+', edifact.getDataElementSeparator());
        assertEquals(':', edifact.getComponentElementSeparator());
        assertEquals('.', edifact.getDecimalMark()); // UNA value ignored, per spec
        assertEquals('*', edifact.getRepetitionSeparator());
        assertEquals(' ', edifact.getReleaseIndicator());
    }

    @Test
    void testDecimalMarkIgnoredVersion4() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+_ *'UNB+UNOA:4+111111111:1+222222222:1+200726:1455+1'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });

        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.initialize());
        assertTrue(edifact.isDecimalMark('.'));
        assertTrue(edifact.isDecimalMark(','));
        assertFalse(edifact.isDecimalMark('_'));
    }

    @Test
    void testBlankSegmentTermPreVersion4() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+.\\* UNB+UNOA:3+111111111:1+222222222:1+200726:1455+1 ".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });

        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.initialize());
        assertEquals(' ', edifact.getSegmentTerminator());
        assertEquals('+', edifact.getDataElementSeparator());
        assertEquals(':', edifact.getComponentElementSeparator());
        assertEquals('.', edifact.getDecimalMark());
        assertEquals('\0', edifact.getRepetitionSeparator());
        assertEquals('\\', edifact.getReleaseIndicator());
    }

    @Test
    void testDecimalMarkUsedPreVersion4() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+,\\* UNB+UNOA:3+111111111:1+222222222:1+200726:1455+1 ".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });

        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.initialize());
        assertFalse(edifact.isDecimalMark('.'));
        assertTrue(edifact.isDecimalMark(','));
    }

    @Test
    void testBlankVersionUNA() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+.?*'UNB+".chars().forEach(c -> {
            location.incrementOffset(c);
            assertTrue(edifact.appendHeader((char) c));
        });
        assertFalse(edifact.appendHeader('+'));
    }

    @Test
    void testBlankVersionUNB() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNB".toCharArray(), 0, 3, location, characters);
        "UNB+".chars().forEach(c -> {
            location.incrementOffset(c);
            assertTrue(edifact.appendHeader((char) c));
        });
        assertNull(edifact.getServiceAdviceLocation());
        assertFalse(edifact.appendHeader('+'));
    }

    @ParameterizedTest
    @ValueSource(chars = { '+', '\'' })
    void testUNBConfirmedAfterVersion(char delimiter) throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNB".toCharArray(), 0, 3, location, characters);
        "UNB+UNOA:3".chars().forEach(c -> {
            location.incrementOffset(c);
            assertTrue(edifact.appendHeader((char) c));
            assertFalse(edifact.isConfirmed());
        });
        assertTrue(edifact.appendHeader(delimiter));
        assertTrue(edifact.isConfirmed());
        assertArrayEquals(new String[] { "UNOA", "3" }, edifact.getVersion());
    }

    @Test
    void testInvalidState_HeaderUBN() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+.?*'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });
        assertNotNull(edifact.getServiceAdviceLocation());
        assertTrue(edifact.appendHeader('U'));
        assertFalse(edifact.appendHeader('B'));
    }

    @Test
    void testInvalidState_HeaderUNC() throws EDIException {
        StaEDIStreamLocation location = new StaEDIStreamLocation();
        CharacterSet characters = new CharacterSet();
        EDIFACTDialect edifact = (EDIFACTDialect) DialectFactory.getDialect("UNA".toCharArray(), 0, 3, location, characters);
        "UNA:+.?*'".chars().forEach(c -> {
            location.incrementOffset(c);
            edifact.appendHeader((char) c);
        });
        assertTrue(edifact.appendHeader('U'));
        assertTrue(edifact.appendHeader('N'));
        assertTrue(edifact.appendHeader('C'));
        assertFalse(edifact.appendHeader('+'));
    }
}
