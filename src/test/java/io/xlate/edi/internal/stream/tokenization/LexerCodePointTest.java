package io.xlate.edi.internal.stream.tokenization;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;

class LexerCodePointTest {

    private static Lexer lexer(byte[] bytes, java.nio.charset.Charset charset) {
        return new Lexer(new ByteArrayInputStream(bytes), charset, null, new StaEDIStreamLocation(), false);
    }

    private static byte[] utf8(int... codePoints) {
        return new String(codePoints, 0, codePoints.length).getBytes(StandardCharsets.UTF_8);
    }

    /*
     * Boundaries between the UTF-8 sequence lengths (1, 2, 3 and 4 bytes) and
     * the first and last code points of the supplementary planes.
     */
    @ParameterizedTest
    @ValueSource(ints = {
                          0x41, 0x7F, // 1 byte
                          0x80, 0x7FF, // 2 bytes
                          0x800, 0xFFFF, // 3 bytes
                          0x10000, 0x1D400, 0x1F600, 0x10FFFF // 4 bytes, supplementary
    })
    void testReadCharacterReturnsCodePoint(int codePoint) throws IOException {
        Lexer lexer = lexer(utf8(codePoint), StandardCharsets.UTF_8);
        assertEquals(codePoint, lexer.readCharacter());
        assertEquals(-1, lexer.readCharacter());
    }

    @Test
    void testReadCharacterMixedSequence() throws IOException {
        Lexer lexer = lexer(utf8(0x41, 0x1D400, 0xE9, 0x20AC, 0x10000, 0x42), StandardCharsets.UTF_8);

        assertEquals(0x41, lexer.readCharacter());
        assertEquals(0x1D400, lexer.readCharacter());
        assertEquals(0xE9, lexer.readCharacter());
        assertEquals(0x20AC, lexer.readCharacter());
        assertEquals(0x10000, lexer.readCharacter());
        assertEquals(0x42, lexer.readCharacter());
        assertEquals(-1, lexer.readCharacter());
    }

    @Test
    void testReadCharacterUtf16SurrogatePair() throws IOException {
        // UTF-16 decodes the surrogate pair in a single step
        Lexer lexer = lexer(new byte[] { (byte) 0xD8, 0x35, (byte) 0xDC, 0x00, 0x00, 0x42 },
                            StandardCharsets.UTF_16BE);

        assertEquals(0x1D400, lexer.readCharacter());
        assertEquals(0x42, lexer.readCharacter());
        assertEquals(-1, lexer.readCharacter());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0x41, 0xE9, 0x20AC, 0xFFFF, 0x10000, 0x1D400, 0x10FFFF })
    void testPutCodePoint(int codePoint) {
        CharBuffer buffer = CharBuffer.allocate(2);
        Lexer.putCodePoint(buffer, codePoint);
        buffer.flip();

        assertEquals(new String(Character.toChars(codePoint)), buffer.toString());
    }
}
