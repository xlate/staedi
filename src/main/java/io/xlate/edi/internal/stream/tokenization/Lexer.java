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

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import io.xlate.edi.internal.stream.CharArraySequence;
import io.xlate.edi.internal.stream.StaEDIStreamLocation;

public class Lexer {

    private static final Logger LOGGER = Logger.getLogger(Lexer.class.getName());

    private enum Mode {
        INTERCHANGE,
        SEGMENT,
        COMPOSITE
    }

    private static final int BYTE_ORDER_MARK = '\uFEFF';

    /**
     * The most element values, including components and repetitions, that may be
     * held in memory while more of their segment is needed. This is well above the
     * size of any segment in use and bounds the memory used by malformed input.
     */
    static final int MAX_HELD_VALUES = 1000;

    private final Deque<Mode> modes = new ArrayDeque<>();
    private State state = State.INITIAL;
    private int previousInput = 0;
    private State previous;

    private interface Notifier {
        boolean execute(State state, int start, int length);
    }

    private final Deque<Notifier> events = new ArrayDeque<>(20);
    private final Deque<State> stateQueue = new ArrayDeque<>(20);
    private final Deque<Integer> startQueue = new ArrayDeque<>(20);
    private final Deque<Integer> lengthQueue = new ArrayDeque<>(20);
    /** Number of element values in the queue */
    private int queuedValues = 0;

    private final InputStream stream;
    private final EventHandler handler;
    private static final Set<String> ASCII_COMPATIBLE_CHARSETS = new HashSet<>(
            Arrays.asList("UTF-8", "US-ASCII", "ISO-8859-1"));

    private CharsetDecoder decoder;
    private final boolean asciiCompatible;
    /* Large enough for one code point: a supplementary character is a surrogate pair. */
    private final char[] readChar = new char[2];
    private CharBuffer readCharBuf = CharBuffer.wrap(readChar);
    private ByteBuffer readByteBuf = ByteBuffer.allocate(4);
    private CharArraySequence elementHolder = new CharArraySequence();

    private final Notifier binaryElementTask = this::binaryElement;
    private final Notifier interchangeStartTask = this::interchangeStart;
    private final Notifier interchangeEndTask = this::interchangeEnd;
    private final Notifier segmentStartTask = this::segmentStart;
    private final Notifier segmentEndTask = this::segmentEnd;
    private final Notifier compositeStartTask = this::compositeStart;
    private final Notifier componentTask = this::component;
    private final Notifier elementTask = this::element;
    private final Notifier compositeEndTask = this::compositeEnd;

    private final StaEDIStreamLocation location;
    private final CharacterSet characters;
    private CharBuffer buffer = CharBuffer.allocate(4096);
    private Dialect dialect;

    private long binaryRemain = -1;
    private InputStream binaryStream = null;

    public Lexer(InputStream stream, Charset charset, EventHandler handler, StaEDIStreamLocation location, boolean extraneousIgnored) {
        if (stream.markSupported()) {
            this.stream = stream;
        } else {
            this.stream = new BufferedInputStream(stream);
        }

        this.handler = handler;
        this.decoder = charset.newDecoder();
        this.asciiCompatible = ASCII_COMPATIBLE_CHARSETS.contains(charset.name());

        this.location = location;
        this.characters = new CharacterSet(extraneousIgnored);
    }

    public Dialect getDialect() {
        return dialect;
    }

    public void invalidate() {
        if (state != State.INVALID) {
            previous = state;
            state = State.INVALID;
        }
    }

    public void setBinaryLength(long binaryLength) {
        this.binaryRemain = binaryLength;

        this.binaryStream = new InputStream() {
            @Override
            public int read() throws IOException {
                int binaryInput = -1;

                if (binaryRemain-- < 1 || (binaryInput = stream.read()) < 0) {
                    state = State.ELEMENT_END_BINARY;
                } else {
                    location.incrementOffset(binaryInput);
                }

                return binaryInput;
            }
        };

        enqueue(binaryElementTask, 0);
        state = State.ELEMENT_DATA_BINARY;
    }

    public boolean hasRemaining() throws IOException {
        stream.mark(200);
        int peekInput;
        boolean spaceOnly = true;

        while ((peekInput = stream.read()) > -1 && spaceOnly) {
            spaceOnly = characters.isWhitespace(peekInput);
        }

        stream.reset();
        return !spaceOnly;
    }

    public void parse() throws IOException, EDIException {
        try {
            parse(this::readCharacterUnchecked);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    void parse(IntSupplier inputSource) throws EDIException {
        if (nextEvent()) {
            return;
        }

        if (state.isInvalid()) {
            // Unable to proceed once the state becomes invalid
            throw invalidStateError(previousInput, state, previous);
        }

        int input = 0;
        boolean eventsReady = false;

        while (!eventsReady && (input = inputSource.getAsInt()) > -1) {
            eventsReady = processInputCharacter(input);
        }

        if (input < 0) {
            throw error(EDIException.INCOMPLETE_STREAM);
        }
    }

    boolean processInputCharacter(int input) throws EDIException {
        if (input == BYTE_ORDER_MARK && state == State.INITIAL && location.getCharacterOffset() == 0) {
            // Skip a byte order mark at the start of the input
            return false;
        }

        boolean eventsReady = false;
        location.incrementOffset(input);

        CharacterClass clazz = characters.getClass(input);
        previous = state;
        previousInput = input;

        state = State.transition(state, dialect, clazz);
        if (LOGGER.isLoggable(Level.FINER)) {
            LOGGER.finer(() -> String.format("%s + (%s, '%s', %s) -> %s", previous, Dialect.getStandard(dialect), new String(Character.toChars(input)), clazz, state));
        }

        switch (state) {
        case INITIAL:
        case TAG_SEARCH:
        case HEADER_EDIFACT_UNB_SEARCH:
            break;
        case HEADER_X12_I:
        case HEADER_X12_S:
        case HEADER_EDIFACT_N:
        case HEADER_EDIFACT_U:
        case HEADER_TRADACOMS_S:
        case HEADER_TRADACOMS_T:
        case TAG_1:
        case TAG_2:
        case TAG_3:
        case TRAILER_X12_I:
        case TRAILER_X12_E:
        case TRAILER_X12_A:
        case TRAILER_EDIFACT_U:
        case TRAILER_EDIFACT_N:
        case TRAILER_EDIFACT_Z:
        case TRAILER_TRADACOMS_E:
        case TRAILER_TRADACOMS_N:
        case TRAILER_TRADACOMS_D:
        case ELEMENT_DATA:
        case TRAILER_ELEMENT_DATA:
            putCodePoint(buffer, input);
            break;
        case ELEMENT_INVALID_DATA:
            if (!characters.isIgnored(input)) {
                putCodePoint(buffer, input);
            }
            break;
        case HEADER_EDIFACT_UNB_1: // U - When UNA is present
        case HEADER_EDIFACT_UNB_2: // N - When UNA is present
        case HEADER_EDIFACT_UNB_3: // B - When UNA is present
            handleStateHeaderTag(input);
            break;
        case HEADER_RELEASE:
        case DATA_RELEASE:
        case TRAILER_RELEASE:
            // Skip this character - next character will be literal value
            break;
        case ELEMENT_DATA_BINARY:
            handleStateElementDataBinary();
            break;
        case INTERCHANGE_CANDIDATE:
            // ISA, UNA, or UNB was found
            handleStateInterchangeCandidate(input);
            break;
        case HEADER_DATA:
        case HEADER_INVALID_DATA:
            handleStateHeaderData(input);
            eventsReady = dialectConfirmed(State.TAG_SEARCH);
            break;
        case HEADER_SEGMENT_BEGIN:
            appendHeader(input);
            openSegment();
            eventsReady = dialectConfirmed(State.ELEMENT_END);
            break;
        case HEADER_ELEMENT_END:
            appendHeader(input);
            handleElement();
            eventsReady = dialectConfirmed(State.ELEMENT_END);
            break;
        case HEADER_COMPONENT_END:
            appendHeader(input);
            handleComponent();
            eventsReady = dialectConfirmed(State.COMPONENT_END);
            break;
        case SEGMENT_BEGIN:
        case TRAILER_BEGIN:
            openSegment();
            eventsReady = nextEvent();
            break;
        case SEGMENT_END:
            closeSegment();
            eventsReady = nextEvent();
            break;
        case SEGMENT_EMPTY:
            emptySegment();
            eventsReady = nextEvent();
            break;
        case COMPONENT_END:
            handleComponent();
            eventsReady = nextEvent();
            break;
        case ELEMENT_END:
        case TRAILER_ELEMENT_END:
        case ELEMENT_REPEAT:
            handleElement();
            eventsReady = nextEvent();
            break;
        case INTERCHANGE_END:
            closeInterchange();
            eventsReady = nextEvent();
            break;
        default:
            if (characters.isIgnored(input)) {
                state = previous;
            } else if (clazz != CharacterClass.INVALID) {
                throw invalidStateError(input, this.state, this.previous);
            } else {
                throw error(EDIException.INVALID_CHARACTER);
            }
        }

        return eventsReady;
    }

    int readCharacterUnchecked() {
        try {
            return readCharacter();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Reads the next character of the input and returns its code point, or -1
     * at the end of the input. A supplementary character (above U+FFFF) is
     * returned as a single code point.
     */
    int readCharacter() throws IOException {
        int next = stream.read();

        if (next < 0) {
            return -1;
        }

        if (asciiCompatible && next < 0x80) {
            return next;
        }

        return decodeCharacter(next);
    }

    /**
     * Decodes one character whose first byte is {@code next}, reading further
     * bytes as the charset requires.
     *
     * @return the code point of the decoded character, or -1 at end of input
     */
    private int decodeCharacter(int next) throws IOException {
        boolean endOfInput = false;
        boolean complete = false;
        int position = 0;

        readCharBuf.clear();
        readByteBuf.clear();
        readByteBuf.put((byte) next);

        do {
            readByteBuf.flip();
            CoderResult cr = decoder.decode(readByteBuf, readCharBuf, endOfInput);

            if (!cr.isUnderflow()) {
                cr.throwException();
            }

            if (endOfInput) {
                complete = true;
            } else if (readCharBuf.position() > 0) {
                // Single character successfully written to the CharBuffer
                complete = true;
            } else {
                next = stream.read();

                if (next < 0) {
                    endOfInput = true;
                    decoder.reset();
                } else {
                    readByteBuf.limit(readByteBuf.capacity());
                    readByteBuf.position(++position);
                    readByteBuf.put((byte) next);
                }
            }
        } while (!complete);

        if (endOfInput) {
            decoder.reset();
        }

        if (readCharBuf.position() == 0 && endOfInput) {
            // Nothing was written to the CharBuffer
            return -1;
        }

        return Character.codePointAt(readChar, 0, readCharBuf.position());
    }

    /**
     * Append a code point to a buffer as one char, or as a surrogate pair when
     * it is supplementary. Avoids allocating for each character.
     */
    static void putCodePoint(CharBuffer target, int codePoint) {
        if (Character.isBmpCodePoint(codePoint)) {
            target.put((char) codePoint);
        } else {
            target.put(Character.highSurrogate(codePoint));
            target.put(Character.lowSurrogate(codePoint));
        }
    }

    /**
     * Append a code point to the dialect header, one char at a time.
     */
    private void appendHeader(int codePoint) {
        if (Character.isBmpCodePoint(codePoint)) {
            dialect.appendHeader((char) codePoint);
        } else {
            dialect.appendHeader(Character.highSurrogate(codePoint));
            dialect.appendHeader(Character.lowSurrogate(codePoint));
        }
    }

    void handleStateHeaderTag(int input) {
        putCodePoint(buffer, input);
        appendHeader(input);
    }

    void handleStateElementDataBinary() {
        /*
         * Not all of the binary data has been consumed. I.e. #next was
         * called before completion.
         */
        if (--binaryRemain < 1) {
            state = State.ELEMENT_END_BINARY;
        }
    }

    void handleStateInterchangeCandidate(int input) throws EDIException {
        putCodePoint(buffer, input);
        final char[] header = buffer.array();
        final int length = buffer.position();
        dialect = DialectFactory.getDialect(header, 0, length, location, characters);
        for (int i = 0; i < length; i++) {
            dialect.appendHeader(header[i]);
        }
        openInterchange();
        openSegment();
    }

    void handleStateHeaderData(int input) throws EDIException {
        appendHeader(input);

        switch (characters.getClass(input)) {
        case SEGMENT_DELIMITER:
            closeSegment();
            state = dialect.getTagSearchState();
            break;
        case SEGMENT_TAG_DELIMITER:
        case ELEMENT_DELIMITER:
        case ELEMENT_REPEATER:
        case COMPONENT_DELIMITER:
        case RELEASE_CHARACTER:
            break;
        default:
            if (!characters.isIgnored(input)) {
                putCodePoint(buffer, input);
            }
            break;
        }
    }

    /**
     * Determine if the input text has been confirmed by the dialect as being
     * initially accepted. If so, transition to the state given by the
     * <code>confirmed</code> parameter.
     *
     * @param confirmed the state to transition to if the dialect is confirmed.
     * @return true if the dialect is confirmed, otherwise false.
     * @throws EDIException when the input text has been rejected by the dialect.
     */
    private boolean dialectConfirmed(State confirmed) throws EDIException {
        if (dialect.isConfirmed()) {
            state = confirmed;
            nextEvent();
            return true;
        } else if (dialect.isRejected()) {
            buffer.clear();
            clearQueues();
            String rejectionMessage = dialect.getRejectionMessage();
            dialect = null;
            state = State.INITIAL;
            throw error(EDIException.INVALID_STATE, rejectionMessage);
        }

        return false;
    }

    private EDIException invalidStateError(int input, State state, State previousState) {
        StringBuilder message = new StringBuilder();
        message.append(state);
        message.append(" (previous: ");
        message.append(previousState);
        message.append("); input: '");
        message.appendCodePoint(input);
        message.append('\'');
        return error(EDIException.INVALID_STATE, message);
    }

    private EDIException error(int code, CharSequence message) {
        return new EDIException(code, message.toString(), location.copy());
    }

    private EDIException error(int code) {
        return new EDIException(code, location.copy());
    }

    private boolean nextEvent() throws EDIException {
        Notifier event = events.peek();
        boolean eventsReady = false;

        if (event != null) {
            events.remove();
            State nextState = stateQueue.remove();
            int start = startQueue.remove();
            int length = lengthQueue.remove();
            eventsReady = event.execute(nextState, start, length);

            if (handler.isValueLimitExceeded()) {
                throw valueLimitError();
            }

            if (events.isEmpty()) {
                buffer.clear();
            }
        }

        return eventsReady;
    }

    private void enqueue(Notifier task, int position) {
        int start;
        int length;

        if (startQueue.isEmpty()) {
            start = 0;
            length = position;
        } else {
            start = startQueue.peekLast() + lengthQueue.peekLast();
            length = position > 0 ? position - start : 0;
        }

        events.add(task);
        stateQueue.add(this.state);
        startQueue.add(start);
        lengthQueue.add(length);
    }

    private void enqueueValue(Notifier task) throws EDIException {
        if (++queuedValues > MAX_HELD_VALUES) {
            throw valueLimitError();
        }

        enqueue(task, buffer.position());
    }

    private EDIException valueLimitError() {
        invalidate(); // Reading may not continue
        buffer.clear();
        clearQueues();
        handler.resetEvents(); // The start of the segment is not given to the application
        return error(EDIException.VALUE_LIMIT_EXCEEDED, "limit is " + MAX_HELD_VALUES);
    }

    private void clearQueues() {
        queuedValues = 0;
        events.clear();
        stateQueue.clear();
        startQueue.clear();
        lengthQueue.clear();
    }

    private void openInterchange() {
        modes.push(Mode.INTERCHANGE);
        enqueue(interchangeStartTask, 0);
    }

    private void closeInterchange() throws EDIException {
        closeSegment();
        popMode(Mode.INTERCHANGE);
        enqueue(interchangeEndTask, 0);
    }

    private void openSegment() {
        modes.push(Mode.SEGMENT);
        enqueue(segmentStartTask, buffer.position());
    }

    private void closeSegment() throws EDIException {
        handleElement();
        popMode(Mode.SEGMENT);
        enqueue(segmentEndTask, 0);
    }

    private void emptySegment() throws EDIException {
        openSegment();
        popMode(Mode.SEGMENT);
        enqueue(segmentEndTask, 0);
    }

    private void handleElement() throws EDIException {
        if (previous != State.ELEMENT_END_BINARY) {
            enqueueValue(elementTask);
        }

        if (inComposite()) {
            closeComposite();
        }
    }

    private void openComposite() {
        modes.push(Mode.COMPOSITE);
        enqueue(compositeStartTask, 0);
    }

    private void handleComponent() throws EDIException {
        if (!inComposite()) {
            openComposite();
        }

        enqueueValue(componentTask);
    }

    private boolean inComposite() {
        return modes.peek() == Mode.COMPOSITE;
    }

    private void closeComposite() throws EDIException {
        popMode(Mode.COMPOSITE);
        enqueue(compositeEndTask, 0);
    }

    void popMode(Mode expected) throws EDIException {
        if (modes.pop() != expected) {
            throw error(EDIException.INVALID_STATE);
        }
    }

    /* test */
    State currentState() {
        return state;
    }

    /* test */
    State previousState() {
        return previous;
    }

    private boolean interchangeStart(State state, int start, int length) {
        handler.interchangeBegin(dialect);
        return true;
    }

    private boolean interchangeEnd(State state, int start, int length) {
        handler.interchangeEnd();
        dialect = null;
        characters.reset();
        return true;
    }

    private boolean segmentStart(State state, int start, int length) {
        String segmentTag = new String(buffer.array(), start, length);
        return handler.segmentBegin(segmentTag);
    }

    private boolean segmentEnd(State state, int start, int length) {
        return handler.segmentEnd();
    }

    private boolean compositeStart(State state, int start, int length) {
        return handler.compositeBegin(false, false);
    }

    private boolean compositeEnd(State state, int start, int length) {
        return handler.compositeEnd(false);
    }

    private boolean binaryElement(State state, int start, int length) {
        boolean eventsReady = handler.binaryData(binaryStream);
        location.setRepeating(false); // Binary data is never followed by a repeat delimiter
        return eventsReady;
    }

    /**
     * Notify the handler of an element, or the last component of a composite. The
     * location is updated here rather than when the delimiter is read because
     * earlier events may still have been in the queue at that time.
     */
    private boolean element(State state, int start, int length) {
        location.setRepeating(state == State.ELEMENT_REPEAT);
        return dequeueValue(start, length);
    }

    private boolean component(State state, int start, int length) {
        return dequeueValue(start, length);
    }

    /**
     * Give an element or component value from the queue to the handler.
     */
    private boolean dequeueValue(int start, int length) {
        queuedValues--;
        elementHolder.set(buffer.array(), start, length);
        return handler.elementData(elementHolder, true);
    }
}
