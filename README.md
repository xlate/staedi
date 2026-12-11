# StAEDI - Streaming API for EDI

![Build](https://github.com/xlate/staedi/actions/workflows/build.yml/badge.svg?branch=master) [![Coverage](https://sonarcloud.io/api/project_badges/measure?project=xlate_staedi&metric=coverage)](https://sonarcloud.io/summary/new_code?id=xlate_staedi) [![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=xlate_staedi&metric=alert_status)](https://sonarcloud.io/dashboard?id=xlate_staedi) [![Join the chat at https://gitter.im/xlate/staedi](https://badges.gitter.im/xlate/staedi.svg)](https://gitter.im/xlate/staedi?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge&utm_content=badge) [![Maven Central](https://img.shields.io/maven-central/v/io.xlate/staedi)](https://central.sonatype.com/artifact/io.xlate/staedi) [![javadoc](https://javadoc.io/badge2/io.xlate/staedi/javadoc.svg)](https://javadoc.io/doc/io.xlate/staedi)

StAEDI is a streaming API for reading, writing, and validating EDI in Java. It follows the conventions of StAX, the streaming XML API in the Java standard library: a pull-based reader that emits events as it moves through the document, and a writer that emits segments and elements as you call it.

[Wiki](https://github.com/xlate/staedi/wiki) | [Javadoc](https://javadoc.io/doc/io.xlate/staedi) | [Support](https://github.com/xlate/staedi/wiki/Support)

![Event flow of an EDI interchange, from start interchange through segments, groups, and transactions to end interchange](staedi_events.png)

## Features

- **Standards:** X12, EDIFACT, and TRADACOMS, including the X12 `ISX` interchange header (release character, version `007040` and later)
- **Streaming reads:** process an interchange as a sequence of events (start and end of interchange, group, transaction, loop, segment, composite, and element) without loading it into memory
- **Streaming writes:** generate an interchange segment by segment, with optional validation against a schema
- **Validation:** control structures are validated out of the box. Standard rules (segment occurrence, element type and length, code values) and implementation rules (for example, HIPAA) are applied when you supply a schema
- **Error reporting:** every validation problem is reported with a type, a location, and a reference to the schema rule it violated
- **Filtering:** wrap a reader in a filter to pass through only the events you need
- **Standard Java interfaces:** read and write EDI through StAX (`XMLStreamReader` and `XMLStreamWriter`), or read it as JSON through Jakarta JSON Processing, javax JSON, or Jackson

## Requirements

- Java 8 or later
- The JSON integrations are optional. Add the library you plan to use to your classpath:
  - `jakarta.json:jakarta.json-api` for Jakarta JSON Processing (JSR-374)
  - `javax.json:javax.json-api` for the JSR-353 API
  - `com.fasterxml.jackson.core:jackson-core` for Jackson

The library is also a JPMS module named `io.xlate.staedi`.

## Installation

```xml
<dependency>
  <groupId>io.xlate</groupId>
  <artifactId>staedi</artifactId>
  <version>1.27.1</version>
</dependency>
```

Check the [Maven Central badge](https://central.sonatype.com/artifact/io.xlate/staedi) for the latest version.

## Supported Standards and Versions

StAEDI includes control schemas for the standards and versions below. The reader selects the correct control schema from the interchange header, so you don't need to specify one when reading.

| Standard | Versions | Control schema |
|----------|----------|----------------|
| X12 | `00200`, `00402`, `00704` | Bundled |
| EDIFACT | Syntax versions 1–3, `4.00`, `4.01`, `4.02` | Bundled |
| TRADACOMS | Version `1` (all versions) | Bundled |

Transaction and message schemas (for example, an X12 `810` or a HIPAA `837` implementation) are not bundled. You supply them as described in [Validating with Schemas](#validating-with-schemas).

## Reading EDI

Input is delivered as a sequence of events from `EDIStreamReader`. In addition to segment and element events, the looping and nested structure of the document is represented by derived events.

```
+ Start Interchange
| +-- Start Segment (ISA / UNB / STX)
| |     Element Data (repeats)
| +-- End Segment (ISA / UNB / STX)
| |
| +-- Start Functional Group (Optional for EDIFACT and TRADACOMS)
| |   +-- Start Segment (GS / UNG / BAT)
| |   |     Element Data (repeats)
| |   +-- End Segment (GS / UNG / BAT)
| |
| |   +-- Start Transaction/Message
| |   |  +-- Start Segment (ST / UNH / MHD)
| |   |  |     Element Data (repeats)
| |   |  +-- End Segment (ST / UNH / MHD)
| |   |
| |   |  // Segments / Loops specific to the transaction
| |   |
| |   |  +-- Start Segment (SE / UNT / MTR)
| |   |  |     Element Data (repeats)
| |   |  +-- End Segment (SE / UNT / MTR)
| |   +-- End Transaction/Message
| |
| |   +-- Start Segment (GE / UNE / EOB)
| |   |     Element Data (repeats)
| |   +-- End Segment (GE / UNE / EOB)
| +-- End Functional Group
| |
| +-- Start Transaction/Message (EDIFACT and TRADACOMS only, if functional group(s) not used)
| |   // Same content as messages within group
| +-- End Transaction/Message
| |
| +-- Start Segment (IEA / UNZ / END)
| |     Element Data (repeats)
| +-- End Segment (IEA / UNZ / END)
+ End Interchange
```

```java
EDIInputFactory factory = EDIInputFactory.newFactory();

try (InputStream stream = new FileInputStream("interchange.edi");
     EDIStreamReader reader = factory.createEDIStreamReader(stream)) {

    while (reader.hasNext()) {
        switch (reader.next()) {
        case START_INTERCHANGE:
            // "X12", "EDIFACT", or "TRADACOMS"
            String standard = reader.getStandard();
            // e.g. [ "00501" ] (X12) or [ "UNOA", "3" ] (EDIFACT)
            String[] version = reader.getVersion();
            break;

        case START_SEGMENT:
            // e.g. "ISA" (X12), "UNB" (EDIFACT), or "STX" (TRADACOMS)
            String segmentName = reader.getText();
            break;

        case ELEMENT_DATA:
            String data = reader.getText();
            break;

        case START_COMPOSITE:
        case END_COMPOSITE:
        case END_SEGMENT:
            break;

        default:
            break;
        }
    }
}
```

`EDIStreamReader` implements `Closeable`, so try-with-resources closes it along with the underlying stream.

### Hierarchical Loops

For X12 documents with hierarchical structures, such as the `HL` segment in HIPAA 837 transactions, the reader nests loops according to the parent-child relationships in the schema. This is controlled by `EDIInputFactory.EDI_NEST_HIERARCHICAL_LOOPS` (enabled by default; see [Configuration](#configuration)).

## Validation and Errors

StAEDI validates the EDI as it reads it. Problems are reported in one of two ways, depending on whether you configure an error reporter.

### Error events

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

### Error reporter

To handle errors outside the event loop, register an `EDIInputErrorReporter` with the factory. Each reader it creates passes validation problems to the reporter. Errors reported this way do not appear as error events.

```java
factory.setErrorReporter((errorType, reader) -> {
    log.warn("{} at {}", errorType, reader.getLocation().getSegmentTag());
});
```

Use an error reporter when you want to collect every problem in a batch and keep reading. Use error events when you want to stop, react, or branch on each problem as it happens.

### Validation Error Types

`EDIStreamValidationError` enumerates the problems StAEDI detects. Some examples:

- Structure: `UNRECOGNIZED_SEGMENT_ID`, `UNEXPECTED_SEGMENT`, `MANDATORY_SEGMENT_MISSING`, `LOOP_OCCURS_OVER_MAXIMUM_TIMES`, `SEGMENT_NOT_IN_PROPER_SEQUENCE`
- Element occurrence: `REQUIRED_DATA_ELEMENT_MISSING`, `TOO_MANY_DATA_ELEMENTS`, `TOO_MANY_REPETITIONS`, `TOO_MANY_COMPONENTS`
- Element data: `DATA_ELEMENT_TOO_SHORT`, `DATA_ELEMENT_TOO_LONG`, `INVALID_CHARACTER_DATA`, `INVALID_CODE_VALUE`, `INVALID_DATE`, `INVALID_TIME`
- Control structure: `CONTROL_REFERENCE_MISMATCH`, `CONTROL_COUNT_DOES_NOT_MATCH_ACTUAL_COUNT`
- Implementation rules: `IMPLEMENTATION_INVALID_CODE_VALUE`, `IMPLEMENTATION_PATTERN_MATCH_FAILURE`, and others prefixed with `IMPLEMENTATION_`

Each type belongs to an event category (`SEGMENT_ERROR`, `ELEMENT_OCCURRENCE_ERROR`, or `ELEMENT_DATA_ERROR`), available from `getCategory()`.

## Validating with Schemas

Control schemas for the interchange and group envelopes are bundled and applied automatically. For transaction-level or implementation-level validation, load a schema with `SchemaFactory` and attach it to the reader when the transaction starts:

```java
SchemaFactory schemaFactory = SchemaFactory.newFactory();
Schema transactionSchema = schemaFactory.createSchema(new URL("file:/path/to/EDISchema810.xml"));

while (reader.hasNext()) {
    switch (reader.next()) {
    case START_TRANSACTION:
        reader.setTransactionSchema(transactionSchema);
        break;
    // ...
    }
}
```

`SchemaFactory.createSchema` accepts a `URL` or an `InputStream`. Schemas are written in the EDI Schema format (see the [wiki](https://github.com/xlate/staedi/wiki) for the format and examples). Implementation schemas, such as HIPAA transaction sets, are created from the implementation guide, and you can use them the same way.

### Disabling Validation of Control Codes

By default, the reader checks that control segments such as the X12 transaction header `ST` contain a known code (for example, a valid transaction set code in `ST01`). It still checks field sizes and types when this check is off.

```java
EDIInputFactory factory = EDIInputFactory.newFactory();
factory.setProperty(EDIInputFactory.EDI_VALIDATE_CONTROL_CODE_VALUES, false);

EDIStreamReader reader = factory.createEDIStreamReader(stream);
```

## Writing EDI

`EDIStreamWriter` writes an interchange in the order it appears in the document. The control segments (interchange, group, and transaction envelopes) are written explicitly, and you supply their control numbers and counts.

```java
EDIOutputFactory factory = EDIOutputFactory.newFactory();

try (OutputStream stream = new FileOutputStream("interchange.edi");
     EDIStreamWriter writer = factory.createEDIStreamWriter(stream)) {

    // Control schema for the envelope segments
    SchemaFactory schemaFactory = SchemaFactory.newFactory();
    Schema controlSchema = schemaFactory.getControlSchema(
            EDIStreamConstants.Standards.X12, new String[] { "00501" });
    writer.setControlSchema(controlSchema);

    writer.startInterchange();

    // Interchange header
    writer.writeStartSegment("ISA")
          .writeElement("00")
          .writeElement("          ")
          .writeElement("00")
          .writeElement("          ")
          .writeElement("ZZ")
          .writeElement("ReceiverID     ")
          .writeElement("ZZ")
          .writeElement("Sender         ")
          .writeElement("203001")
          .writeElement("1430")
          .writeElement("^")
          .writeElement("00501")
          .writeElement("000000001")
          .writeElement("0")
          .writeElement("P")
          .writeElement(":")
          .writeEndSegment();

    // Functional group header
    int groupCount = 1;
    int txCount = 0;
    writer.writeStartSegment("GS")
          .writeElement("FA");
    // ... remaining GS elements, then transactions (ST ... SE),
    // incrementing txCount for each transaction ...

    // Functional group trailer: transaction count must match the ST/SE pairs
    writer.writeStartSegment("GE")
          .writeElement(String.valueOf(txCount))
          .writeElement("1")
          .writeEndSegment();

    // Interchange trailer: group count must match the GS/GE pairs
    writer.writeStartSegment("IEA")
          .writeElement(String.valueOf(groupCount))
          .writeElement("000000001")
          .writeEndSegment();

    writer.endInterchange();
}
```

EDIFACT and TRADACOMS use the same methods with their own segment names (for example, `UNB` and `UNH` in EDIFACT, or `STX` and `MHD` in TRADACOMS).

### Writer Validation

When you set a control schema or a transaction schema, the writer validates each element against it as it is written. Problems are reported to an `EDIOutputErrorReporter`:

```java
factory.setErrorReporter((errorType, writer, location, data, typeReference) -> {
    System.err.printf("%s at segment %s: %s%n", errorType, location.getSegmentTag(), data);
});
```

Problems that cannot be recovered from are thrown as `EDIStreamException`.

### Writer Output Options

| Property | Default | Effect |
|----------|---------|--------|
| `EDIOutputFactory.PRETTY_PRINT` | `false` | Writes a platform line separator after each segment terminator |
| `EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS` | `false` | Omits empty trailing elements and components |
| `EDIOutputFactory.FORMAT_ELEMENTS` | `false` | Pads elements to the minimum length given by the schema (requires a schema) |

## Advanced Usage

### Binary Segments

X12 binary segments (`BIN`) carry a length followed by raw data. When the reader reaches the length element, read it, pass it to `setBinaryDataLength`, and then read the `ELEMENT_DATA_BINARY` event:

```java
if (reader.getEventType() == EDIStreamEvent.START_SEGMENT && "BIN".equals(reader.getText())) {
    reader.next();
    reader.setBinaryDataLength(Long.parseLong(reader.getText()));
    reader.next(); // ELEMENT_DATA_BINARY
    InputStream binary = reader.getBinaryData();
}
```

### Filtering Events

`EDIInputFactory.createFilteredReader` wraps a reader in a filter. The filter's `accept` method is called for each event, and returns `true` to pass the event through. The filter must not change the reader's state.

```java
EDIStreamReader filtered = factory.createFilteredReader(reader,
        r -> r.getEventType() != EDIStreamEvent.ELEMENT_DATA_BINARY);
```

### Locating Problems

`reader.getLocation()` returns a `Location` with the line, column, character offset, segment position and tag, element position, element occurrence, and component position. Use these to report errors back to a trading partner.

### Configuration

Set properties on `EDIInputFactory` or `EDIOutputFactory` before creating readers or writers.

**Reader properties** (`EDIInputFactory`):

| Property | Default | Effect |
|----------|---------|--------|
| `EDI_VALIDATE_CONTROL_CODE_VALUES` | `true` | Checks code values in control segments (for example, `ST01`). Size and type checks still run when disabled. |
| `EDI_IGNORE_EXTRANEOUS_CHARACTERS` | See Javadoc | Ignores control characters (0x00–0x1F and 0x7F) in the input |
| `EDI_NEST_HIERARCHICAL_LOOPS` | `true` | Nests loops according to the parent-child links in the schema (for example, the X12 `HL` segment) |
| `EDI_TRIM_DISCRIMINATOR_VALUES` | `false` | Trims whitespace from values before matching them to loop and segment discriminators in an implementation schema |

**Reader properties for XML** (`XMLStreamReader` created from an `EDIInputFactory`):

| Property | Default | Effect |
|----------|---------|--------|
| `XML_DECLARE_TRANSACTION_XMLNS` | See Javadoc | Adds XML namespace declarations to the `TRANSACTION` element, in addition to the `INTERCHANGE` element |
| `XML_WRAP_TRANSACTION_CONTENTS` | See Javadoc | Wraps the body of each transaction in an element in the loops namespace, named `<Standard>-<TransactionCode>-<Version>` |
| `XML_USE_SEGMENT_IMPLEMENTATION_CODES` | `false` | Names segment elements by the `code` attribute in the implementation schema |

**Reader properties for JSON**:

| Property | Default | Effect |
|----------|---------|--------|
| `JSON_NULL_EMPTY_ELEMENTS` | `false` | Represents empty simple elements as JSON `null` |
| `JSON_OBJECT_ELEMENTS` | `false` | Represents simple elements as JSON objects rather than primitive values |

**Writer properties** (`EDIOutputFactory`): see [Writer Output Options](#writer-output-options).

Set a property with `factory.setProperty(name, value)`.

## Using StAX (XML) and JSON

### XML

`EDIInputFactory.createXMLStreamReader` and `EDIOutputFactory.createXMLStreamWriter` wrap an EDI reader or writer in the standard `XMLStreamReader` and `XMLStreamWriter` interfaces. Each interchange, group, transaction, loop, and segment appears as an XML element.

```java
XMLStreamReader xml = inputFactory.createXMLStreamReader(reader);
XMLStreamWriter xmlOut = outputFactory.createXMLStreamWriter(writer);
```

Use the XML view when you want to process EDI with tools that work on StAX streams.

### JSON

`EDIInputFactory.createJsonParser` returns a JSON parser for the given reader. Pass the parser type you want, and the matching JSON library must be on your classpath:

```java
// Jakarta JSON Processing
jakarta.json.stream.JsonParser json =
        factory.createJsonParser(reader, jakarta.json.stream.JsonParser.class);

// Jackson
com.fasterxml.jackson.core.JsonParser jackson =
        factory.createJsonParser(reader, com.fasterxml.jackson.core.JsonParser.class);
```

JSON is read-only. Use the reader properties `JSON_NULL_EMPTY_ELEMENTS` and `JSON_OBJECT_ELEMENTS` to control how elements are represented.

## Support

Support is available to assist with incorporating StAEDI into your business's application. Available services include
- **Development of EDI validation schemas** using your documentation (e.g. PDF)
- **Integrating StAEDI** into your Java application
- **Troubleshooting issues** with your existing integration (not including StAEDI bugs - please open an issue)

Please email ***contact at xlate dot io*** for more information.

## Have a Question?

If you have a question about StAEDI that may not require the opening of an issue, please head to the StAEDI Gitter channel at https://gitter.im/xlate/staedi to discuss.

## Contributing

Bug reports and feature requests are welcome as [GitHub issues](https://github.com/xlate/staedi/issues). Please include a sample EDI document, with any sensitive data removed, when reporting a parsing or validation problem.

## License

StAEDI is licensed under the [Apache License, Version 2.0](LICENSE).
