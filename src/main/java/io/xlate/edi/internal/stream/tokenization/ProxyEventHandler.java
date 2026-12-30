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

import java.io.InputStream;
import java.nio.CharBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.function.Function;

import io.xlate.edi.internal.stream.StaEDIStreamLocation;
import io.xlate.edi.internal.stream.validation.UsageError;
import io.xlate.edi.internal.stream.validation.Validator;
import io.xlate.edi.internal.stream.validation.ValidatorConfig;
import io.xlate.edi.schema.EDIElementPosition;
import io.xlate.edi.schema.EDILoopType;
import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDIType;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamValidationError;

public class ProxyEventHandler implements EventHandler {

    public static final String LOOP_CODE_GROUP = EDIType.Type.GROUP.toString();
    public static final String LOOP_CODE_TRANSACTION = EDIType.Type.TRANSACTION.toString();

    private final StaEDIStreamLocation location;
    private final boolean nestHierarchicalLoops;
    private final ValidatorConfig config;

    private Schema controlSchema;
    private Validator controlValidator;

    private Schema transactionSchema;
    private Validator transactionValidator;

    private boolean transactionSchemaAllowed = false;
    private boolean transaction = false;

    private InputStream binary;
    private String segmentTag;

    private final Queue<StreamEvent> eventPool = new ArrayDeque<>();
    private final EventQueue eventQueue = new EventQueue();
    /** Number of element values received since the queue was last emptied */
    private int heldValues = 0;

    private final Deque<HierarchicalLevel> openLevels = new ArrayDeque<>();

    static class HierarchicalLevel {
        final String id;
        final StreamEvent event;

        HierarchicalLevel(String id, StreamEvent event) {
            this.id = id;
            this.event = event;
        }

        boolean isParentOf(String parentId) {
            return !parentId.isEmpty() && parentId.equals(id);
        }
    }

    private boolean levelCheckPending;
    private StreamEvent currentSegmentBegin;
    private StreamEvent startedLevel;
    private EDIElementPosition levelIdPosition;
    private String startedLevelId;
    private EDIElementPosition parentIdPosition;
    private String startedLevelParentId;

    private Dialect dialect;

    public ProxyEventHandler(StaEDIStreamLocation location, Schema controlSchema, boolean nestHierarchicalLoops, ValidatorConfig config) {
        this.location = location;
        this.config = config;
        this.nestHierarchicalLoops = nestHierarchicalLoops;

        setControlSchema(controlSchema);
    }

    public void setControlSchema(Schema controlSchema) {
        if (controlValidator != null) {
            throw new IllegalStateException("control validator already created");
        }

        this.controlSchema = controlSchema;
        controlValidator = Validator.forSchema(controlSchema, null, config);

        if (controlValidator != null) {
            controlValidator.setControlLocation(location);
        }
    }

    public boolean isTransactionSchemaAllowed() {
        return transactionSchemaAllowed;
    }

    public Schema getTransactionSchema() {
        return this.transactionSchema;
    }

    public void setTransactionSchema(Schema transactionSchema) {
        if (!Objects.equals(this.transactionSchema, transactionSchema)) {
            this.transactionSchema = transactionSchema;
            transactionValidator = Validator.forSchema(transactionSchema, controlSchema, config);
        }
    }

    @Override
    public void resetEvents() {
        eventPool.addAll(eventQueue);
        eventQueue.clear();
        heldValues = 0;
    }

    public EDIStreamEvent getEvent() {
        return current(StreamEvent::getType, null);
    }

    public boolean additionalEventsRequired() {
        StreamEvent first = eventQueue.peekFirst();

        if (first != null && first.getType() == EDIStreamEvent.START_TRANSACTION) {
            /*
             * When the START_TRANSACTION event is next up in the queue, this will
             * signal to the reader to continue feeding the lexer until the end of the
             * transaction header segment so that all metadata (type and version) are
             * available _starting with_ the START_TRANSACTION.
             */
            return eventQueue.getLast().getType() != EDIStreamEvent.END_SEGMENT;
        }

        return false;
    }

    public CharBuffer getCharacters() {
        return current(StreamEvent::getData, null);
    }

    public boolean hasNext() {
        // Current event is in the first position, second will be used for `nextEvent`
        return eventQueue.size() > 1;
    }

    public boolean nextEvent() {
        if (eventQueue.isEmpty()) {
            return false;
        }

        StreamEvent lastEvent = eventQueue.removeFirst();

        if (lastEvent.getType() == EDIStreamEvent.END_TRANSACTION) {
            /*
             * Retain the transaction metadata in the dialect until after
             * the reader is past END_TRANSACTION.
             */
            dialect.transactionEnd();
        }

        eventPool.add(lastEvent);
        return !eventQueue.isEmpty();
    }

    public EDIStreamValidationError getErrorType() {
        return current(StreamEvent::getErrorType, null);
    }

    public String getReferenceCode() {
        return current(StreamEvent::getReferenceCode, null);
    }

    public StaEDIStreamLocation getLocation() {
        return current(StreamEvent::getLocation, this.location);
    }

    <T> T current(Function<StreamEvent, T> mapper, T defaultValue) {
        final T value;

        if (eventQueue.isEmpty()) {
            value = defaultValue;
        } else {
            value = mapper.apply(eventQueue.getFirst());
        }

        return value;
    }

    StreamEvent getPooledEvent() {
        return eventPool.isEmpty() ? new StreamEvent() : eventPool.remove();
    }

    public InputStream getBinary() {
        return binary;
    }

    public void setBinary(InputStream binary) {
        this.binary = binary;
    }

    public EDIReference getSchemaTypeReference() {
        return current(StreamEvent::getTypeReference, null);
    }

    @Override
    public void interchangeBegin(Dialect dialect) {
        this.dialect = dialect;
        enqueueEvent(EDIStreamEvent.START_INTERCHANGE, EDIStreamValidationError.NONE, "", null, location);
    }

    @Override
    public void interchangeEnd() {
        Validator validator = validator();

        if (validator != null) {
            validator.validateLoopSyntax(this);
            validator.reportPendingUsage(this);
            validator.reset();
        }

        enqueueEvent(EDIStreamEvent.END_INTERCHANGE, EDIStreamValidationError.NONE, "", null, location);
    }

    @Override
    public void loopBegin(EDIReference typeReference) {
        final String loopCode = typeReference.getReferencedType().getCode();

        if (LOOP_CODE_TRANSACTION.equals(loopCode)) {
            transaction = true;
            transactionSchemaAllowed = true;
            enqueueEvent(EDIStreamEvent.START_TRANSACTION, EDIStreamValidationError.NONE, null, typeReference, location);
            if (transactionValidator != null) {
                transactionValidator.reset();
            }
        } else if (LOOP_CODE_GROUP.equals(loopCode)) {
            enqueueEvent(EDIStreamEvent.START_GROUP, EDIStreamValidationError.NONE, null, typeReference, location);
        } else {
            enqueueEvent(EDIStreamEvent.START_LOOP, EDIStreamValidationError.NONE, null, typeReference, location);

            if (nestHierarchicalLoops && isHierarchicalLoop(typeReference.getReferencedType())) {
                EDILoopType loop = (EDILoopType) typeReference.getReferencedType();
                startedLevel = eventQueue.getLast();
                levelIdPosition = loop.getLevelIdPosition();
                parentIdPosition = loop.getParentIdPosition();
                levelCheckPending = true;
            }
        }
    }

    @Override
    public void loopEnd(EDIReference typeReference) {
        final String loopCode = typeReference.getReferencedType().getCode();

        // Validator can not be null when a loopEnd event has been signaled.
        validator().validateLoopSyntax(this);

        if (LOOP_CODE_TRANSACTION.equals(loopCode)) {
            transaction = false;
            enqueueEvent(EDIStreamEvent.END_TRANSACTION, EDIStreamValidationError.NONE, null, typeReference, location);
        } else if (LOOP_CODE_GROUP.equals(loopCode)) {
            dialect.groupEnd();
            enqueueEvent(EDIStreamEvent.END_GROUP, EDIStreamValidationError.NONE, null, typeReference, location);
        } else if (nestHierarchicalLoops && isHierarchicalLoop(typeReference.getReferencedType())) {
            levelCheckPending = true;
        } else {
            enqueueEvent(EDIStreamEvent.END_LOOP, EDIStreamValidationError.NONE, null, typeReference, location);
        }
    }

    @Override
    public boolean segmentBegin(String segmentTag) {
        location.incrementSegmentPosition(segmentTag);
        this.segmentTag = segmentTag;

        /*
         * If this is the start of a transaction, loopStart will be called from the validator and
         * transactionSchemaAllowed will be `true` for the duration of the start-transaction segment.
         */
        transactionSchemaAllowed = false;
        Validator validator = validator();
        boolean eventsReady = true;
        EDIReference typeReference = null;
        clearLevelCheck();
        StaEDIStreamLocation segmentLocation = location;

        if (dialect.isServiceAdviceSegment(segmentTag)) {
            segmentLocation = dialect.getServiceAdviceLocation();
        } else if (validator != null) {
            validator.validateSegment(this, segmentTag);
            typeReference = validator.getSegmentReference();
            eventsReady = !validator.isPendingDiscrimination();
        }

        if (exitTransaction(segmentTag)) {
            // Validate the syntax for the elements directly within the transaction loop
            if (validator != null) {
                validator.validateLoopSyntax(this);
            }

            transaction = false;

            // Now the control validator after setting transaction to false
            validator = validator();
            validator.validateSegment(this, segmentTag);
            typeReference = validator().getSegmentReference();
        }

        if (controlValidator != null) {
            controlValidator.countSegment(segmentTag);
        }

        enqueueEvent(EDIStreamEvent.START_SEGMENT, EDIStreamValidationError.NONE, segmentTag, typeReference, segmentLocation);
        currentSegmentBegin = eventQueue.getLast();
        return !levelCheckPending && eventsReady;
    }

    boolean exitTransaction(CharSequence tag) {
        return transaction
                && !transactionSchemaAllowed
                && controlSchema != null
                && controlSchema.containsSegment(tag.toString());
    }

    @Override
    public boolean segmentEnd() {
        Validator validator = validator();
        EDIReference typeReference = null;

        if (validator != null) {
            validator.clearImplementationCandidates(this);
            validator.validateSyntax(dialect, this, this, location, false);
            validator.validateVersionConstraints(dialect, this, null);
            typeReference = validator.getSegmentReference();
        }

        if (levelCheckPending) {
            performLevelCheck();
        }

        location.clearSegmentLocations(true);
        enqueueEvent(EDIStreamEvent.END_SEGMENT, EDIStreamValidationError.NONE, segmentTag, typeReference, location);
        return true;
    }

    @Override
    public boolean compositeBegin(boolean isNil, boolean derived) {
        if (!derived) {
            location.incrementElement(true);
        }
        location.setComposite(true);

        EDIReference typeReference = null;
        boolean eventsReady = true;
        Validator validator = validator();

        if (validator != null && !isNil) {
            boolean invalid = !validator.validCompositeOccurrences(dialect, location);
            typeReference = validator.getCompositeReference();

            if (invalid) {
                List<UsageError> errors = validator.getElementErrors();

                for (UsageError error : errors) {
                    enqueueEvent(error.getError().getCategory(), error.getError(), "", error.getTypeReference(), location);
                }
            }

            eventsReady = !validator.isPendingDiscrimination();
        }

        enqueueEvent(EDIStreamEvent.START_COMPOSITE, EDIStreamValidationError.NONE, "", typeReference, location);
        return !levelCheckPending && eventsReady;
    }

    @Override
    public boolean compositeEnd(boolean isNil) {
        boolean eventsReady = true;

        if (validator() != null && !isNil) {
            validator().validateSyntax(dialect, this, this, location, true);
            eventsReady = !validator().isPendingDiscrimination();
        }

        location.clearComponentPosition();
        enqueueEvent(EDIStreamEvent.END_COMPOSITE, EDIStreamValidationError.NONE, "", null, location);
        return !levelCheckPending && eventsReady;
    }

    @Override
    public boolean elementData(CharSequence text, boolean fromStream) {
        location.incrementElement(false);

        if (fromStream) {
            heldValues++;
        }

        boolean derivedComposite;
        EDIReference typeReference;
        final boolean compositeFromStream = location.getComponentPosition() > -1;

        dialect.elementData(text, location);
        Validator validator = validator();
        boolean valid;

        if (levelCheckPending && startedLevel != null) {
            setLevelIdentifiers(text);
        }

        /*
         * The first component of a composite was the only element received
         * for the composite. It was found to be a composite via the schema
         * and the composite begin/end events must be generated.
         **/
        final boolean componentReceivedAsSimple;

        if (validator != null) {
            derivedComposite = !compositeFromStream && validator.isComposite(dialect, location);
            componentReceivedAsSimple = derivedComposite && fromStream;

            if (componentReceivedAsSimple) {
                this.compositeBegin(text.length() == 0, true);
                location.incrementComponentPosition();
            }

            valid = validator.validateElement(dialect, location, text, derivedComposite, null);
            typeReference = validator.getElementReference();
            enqueueElementOccurrenceErrors(text, validator, valid);
        } else {
            valid = true;
            derivedComposite = false;
            componentReceivedAsSimple = false;
            typeReference = null;
        }

        enqueueElementErrors(text, validator, valid);

        boolean eventsReady = true;

        if (fromStream && (!derivedComposite || text.length() > 0) /* Not an inferred element */) {
            enqueueEvent(EDIStreamEvent.ELEMENT_DATA,
                         EDIStreamValidationError.NONE,
                         text,
                         typeReference,
                         location);

            eventsReady = selectImplementationIfPending(validator, eventsReady);
        }

        if (componentReceivedAsSimple) {
            this.compositeEnd(text.length() == 0);
            location.clearComponentPosition();
        }

        return !levelCheckPending && eventsReady;
    }

    @Override
    public boolean isValueLimitExceeded() {
        if (heldValues > Lexer.MAX_HELD_VALUES) {
            return true;
        }

        // The validator also holds values that have already been given to the application
        Validator validator = validator();
        return validator != null && validator.getHeldValueCount() > Lexer.MAX_HELD_VALUES;
    }

    boolean selectImplementationIfPending(Validator validator, boolean eventsReadyDefault) {
        if (validator != null && validator.isPendingDiscrimination()) {
            return validator.selectImplementation(dialect, eventQueue, this);
        }

        return eventsReadyDefault;
    }

    void clearLevelCheck() {
        levelCheckPending = false;
        currentSegmentBegin = null;
        startedLevel = null;

        levelIdPosition = null;
        startedLevelId = "";

        parentIdPosition = null;
        startedLevelParentId = "";
    }

    boolean isHierarchicalLoop(EDIType type) {
        EDILoopType loop = (EDILoopType) type;

        return loop.getLevelIdPosition() != null &&
                loop.getParentIdPosition() != null;
    }

    void setLevelIdentifiers(CharSequence text) {
        if (levelIdPosition.matchesLocation(location)) {
            startedLevelId = text.toString();
        }

        if (parentIdPosition.matchesLocation(location)) {
            startedLevelParentId = text.toString();
        }
    }

    void performLevelCheck() {
        if (startedLevel != null) {
            completeLevel(startedLevel, startedLevelParentId);

            StreamEvent openLevel = getPooledEvent();
            openLevel.update(EDIStreamEvent.END_LOOP, startedLevel.errorType, startedLevel.data, startedLevel.typeReference, startedLevel.location);

            /*
             * startedLevelId will not be null due to Validator#validateSyntax.
             * Although the client never sees the generated element event, here
             * it will be an empty string.
             */
            openLevels.addLast(new HierarchicalLevel(startedLevelId, openLevel));
        } else {
            completeLevel(currentSegmentBegin, "");
        }

        clearLevelCheck();
    }

    void completeLevel(StreamEvent successor, String parentId) {
        int position = -1; // Found once, each completed level is then placed directly before the successor

        while (!openLevels.isEmpty() && !openLevels.getLast().isParentOf(parentId)) {
            HierarchicalLevel completed = openLevels.removeLast();
            completed.event.location.set(location);
            completed.event.location.clearSegmentLocations(true);

            if (position < 0) {
                position = eventQueue.indexOf(successor);
            }

            eventQueue.add(position++, completed.event);
        }
    }

    void enqueueElementOccurrenceErrors(CharSequence text, Validator validator, boolean valid) {
        if (valid) {
            return;
        }

        /*
         * Process element-level errors before possibly starting a
         * composite or reporting other data-related errors.
         */
        List<UsageError> errors = validator.getElementErrors();
        Iterator<UsageError> cursor = errors.iterator();

        while (cursor.hasNext()) {
            UsageError error = cursor.next();

            switch (error.getError()) {
            case TOO_MANY_DATA_ELEMENTS:
            case TOO_MANY_REPETITIONS:
                enqueueEvent(error.getError().getCategory(),
                             error.getError(),
                             text,
                             error.getTypeReference(),
                             location);
                cursor.remove();
                //$FALL-THROUGH$
            default:
                continue;
            }
        }
    }

    void enqueueElementErrors(CharSequence text, Validator validator, boolean valid) {
        if (valid) {
            return;
        }

        List<UsageError> errors = validator.getElementErrors();

        for (UsageError error : errors) {
            enqueueEvent(error.getError().getCategory(),
                         error.getError(),
                         text,
                         error.getTypeReference(),
                         location);
        }
    }

    public boolean isBinaryElementLength() {
        return validator() != null && validator().isBinaryElementLength();
    }

    @Override
    public boolean binaryData(InputStream binaryStream) {
        location.incrementElement(false);
        Validator validator = validator();
        EDIReference typeReference = validator != null ? validator.getElementReference() : null;
        enqueueEvent(EDIStreamEvent.ELEMENT_DATA_BINARY, EDIStreamValidationError.NONE, "", typeReference, location);
        setBinary(binaryStream);
        return true;
    }

    @Override
    public void segmentError(CharSequence token, EDIReference typeReference, EDIStreamValidationError error) {
        enqueueEvent(EDIStreamEvent.SEGMENT_ERROR, error, token, typeReference, location);
    }

    @Override
    public void elementError(final EDIStreamEvent event,
                             final EDIStreamValidationError error,
                             final EDIReference typeReference,
                             final CharSequence data,
                             final int element,
                             final int component,
                             final int repetition) {

        StaEDIStreamLocation copy = location.copy();
        copy.setElementPosition(element);
        copy.setElementOccurrence(repetition);
        copy.setComponentPosition(component);

        enqueueEvent(event, error, data, typeReference, copy);
    }

    private Validator validator() {
        // Do not use the transactionValidator in the period where it may be set/mutated by the user
        return transaction && !transactionSchemaAllowed ? transactionValidator : controlValidator;
    }

    private void enqueueEvent(EDIStreamEvent event,
                              EDIStreamValidationError error,
                              CharSequence data,
                              EDIReference typeReference,
                              StaEDIStreamLocation location) {

        StreamEvent target = getPooledEvent();
        target.update(event, error, data, typeReference, location);

        eventQueue.add(target);
    }

}
