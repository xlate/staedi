# Error Handling

StAEDI validates EDI as it reads and writes it. This guide covers how problems are reported in each direction, and how to find where they happened. For the schema rules that drive validation, see [Validation](validation.md).

## Reading: error events

By default, each problem appears in the event stream as an error event. Call `getErrorType()` to find out what went wrong, and `getLocation()` to find where:

| Event | Meaning |
|-------|---------|
| `SEGMENT_ERROR` | A segment is unexpected, missing, out of sequence, or not allowed in the transaction |
| `ELEMENT_OCCURRENCE_ERROR` | An element is missing, repeated too often, or exceeds its component or repetition limits |
| `ELEMENT_DATA_ERROR` | An element's value is the wrong length, type, or code, or a control number doesn't match |

```java
case SEGMENT_ERROR:
case ELEMENT_OCCURRENCE_ERROR:
case ELEMENT_DATA_ERROR:
    EDIStreamValidationError error = reader.getErrorType();
    Location location = reader.getLocation();
    System.err.printf("%s at line %d, column %d (segment %s, element %d)%n",
            error,
            location.getLineNumber(),
            location.getColumnNumber(),
            location.getSegmentTag(),
            location.getElementPosition());
    break;
```

`reader.getReferenceCode()` and `reader.getSchemaTypeReference()` return the schema rule that the data violated, when one applies.

Use error events when you want to stop, react, or branch on each problem as it happens.

## Reading: error reporter

To handle errors outside the event loop, register an `EDIInputErrorReporter` with the factory. Each reader it creates passes validation problems to the reporter. Errors reported this way do not appear as error events:

```java
factory.setErrorReporter((errorType, reader) -> {
    log.warn("{} at {}", errorType, reader.getLocation().getSegmentTag());
});
```

Use an error reporter when you want to collect every problem in a batch and keep reading.

Problems that cannot be recovered from are still thrown as `EDIStreamException`.

## Reading: limits

The reader sometimes holds the elements of a segment in memory until it has read more of the segment, for example in an interchange or transaction header, or until a discriminator is found. It holds at most 1,000 values, counting each element, component, and repetition. An `EDIStreamException` is thrown when a segment exceeds the limit, and the reader cannot continue. Segments that do not need to be held have no such limit.

## Writing: exceptions and the error reporter

When writing, errors are thrown to the application as `EDIValidationException`. Each call to a write method can produce one or more errors. The first is the exception itself, and the rest are available from `getNextException()`:

```java
try {
    writer.writeStartSegment("GS")
          .writeElement("FA");
} catch (EDIValidationException e) {
    for (EDIValidationException ex = e; ex != null; ex = ex.getNextException()) {
        System.err.printf("%s at segment %s: %s%n",
                ex.getError(), ex.getLocation().getSegmentTag(), ex.getData());
    }
}
```

If the exception is thrown while an element or component is being written or ended, that element or component remains open. To continue writing, call `endElement()` or `endComponent()`. The value is not validated again. Do not write more text before ending it, because that text is neither validated nor formatted.

A value that depends on a version not known when it was written, such as X12 `GS04`, is validated by `writeEndSegment()`. If the exception is thrown for such a value, the element is already complete and only the segment remains open. To continue writing, call `writeEndSegment()` again.

When an implementation schema uses a discriminator, the implementation's rules for the elements before it are checked while the discriminator is written. The exception then has the location of the earlier element, and the discriminator is the element that remains open. The discriminator is not written, unless its text was given to `writeElementData` without `FORMAT_ELEMENTS` enabled.

`endInterchange()` reports segments that are still required by the schemas in use, such as a missing `IEA` or `UNZ`. The error is `MANDATORY_SEGMENT_MISSING`, or for the rules of an implementation schema `IMPLEMENTATION_SEGMENT_BELOW_MINIMUM_USE` or `IMPLEMENTATION_LOOP_OCCURS_UNDER_MINIMUM_TIMES`. If the exception is thrown, the interchange remains open. Either write the missing segments, or call `endInterchange()` again to end it without them.

The XML writer throws an `XMLStreamException` with the `EDIValidationException` as its cause. The same rule applies: an element, component, or segment rejected by `writeEndElement()` or `writeEmptyElement()` remains open. To continue writing, call `writeEndElement()` again. If `writeStartElement()` throws because an element skipped before it is required, call `writeStartElement()` again.

To handle writer problems without exceptions, register an `EDIOutputErrorReporter` with the factory. Errors reported this way are not thrown:

```java
factory.setErrorReporter((errorType, writer, location, data, typeReference) -> {
    System.err.printf("%s at segment %s: %s%n", errorType, location.getSegmentTag(), data);
});
```

Problems that cannot be recovered from are thrown as `EDIStreamException`.

The writer may reuse `data` after the reporter returns. Call `data.toString()` to keep the value (`data` may be null).

## Error types

`EDIStreamValidationError` enumerates the problems StAEDI detects. Some examples:

- Structure: `UNRECOGNIZED_SEGMENT_ID`, `UNEXPECTED_SEGMENT`, `MANDATORY_SEGMENT_MISSING`, `LOOP_OCCURS_OVER_MAXIMUM_TIMES`, `SEGMENT_NOT_IN_PROPER_SEQUENCE`
- Element occurrence: `REQUIRED_DATA_ELEMENT_MISSING`, `TOO_MANY_DATA_ELEMENTS`, `TOO_MANY_REPETITIONS`, `TOO_MANY_COMPONENTS`
- Element data: `DATA_ELEMENT_TOO_SHORT`, `DATA_ELEMENT_TOO_LONG`, `INVALID_CHARACTER_DATA`, `INVALID_CODE_VALUE`, `INVALID_DATE`, `INVALID_TIME`
- Control structure: `CONTROL_REFERENCE_MISMATCH`, `CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT`
- Implementation rules: `IMPLEMENTATION_INVALID_CODE_VALUE`, `IMPLEMENTATION_PATTERN_MATCH_FAILURE`, and others prefixed with `IMPLEMENTATION_`

Each type belongs to an event category (`SEGMENT_ERROR`, `ELEMENT_OCCURRENCE_ERROR`, or `ELEMENT_DATA_ERROR`), available from `getCategory()`.

## Locating problems

`reader.getLocation()` returns a `Location` with the line, column, character offset, segment position and tag, element position, element occurrence, and component position. Use these to report errors back to a trading partner.

The same `Location` type is available from `EDIValidationException` when writing.
