# Writing EDI

This guide assumes you know basic EDI structures and terminology.

Writing EDI is done by calling `EDIStreamWriter` methods in the order the segments must appear in the output. Control segments (interchange, group, and transaction envelopes) are written explicitly, so you supply their control numbers and counts.

## Control schemas

A control schema lets the writer validate the envelope segments and fill in formatting rules from the schema. It is also required for validation with a transaction schema. To use a bundled control schema, give the standard and version when starting the interchange:

```java
writer.startInterchange(EDIStreamConstants.Standards.X12, "00501");
```

Give the version as you write it in the interchange header:

| Standard | Version | Example |
|----------|---------|---------|
| X12 | `ISA12` | `"00501"` |
| EDIFACT | The components of `UNB01` | `"UNOA", "3"` or `"UNOA", "4", "", "", "02"` |
| TRADACOMS | The components of `STX01` | `"ANA", "1"` |

An `EDIStreamException` is thrown if there is no control schema for the version, or if the header you write has a different standard or version. In the second case, none of the interchange is written to the output. If the version is different, the interchange cannot be continued.

To give the standard and version when using `XMLStreamWriter`, see [XML](xml.md#the-interchange-element).

To use your own control schema, set the schema on the `EDIStreamWriter` before starting the interchange. A bundled schema may be looked up by standard and version:

```java
SchemaFactory schemaFactory = SchemaFactory.newFactory();
Schema controlSchema = schemaFactory.getControlSchema(
        EDIStreamConstants.Standards.X12, new String[] { "00501" });
writer.setControlSchema(controlSchema);
writer.startInterchange();
```

Use `startInterchange()` without arguments in this case. Giving a standard and version replaces the schema that you set.

Set a transaction schema on the writer in the same way with `setTransactionSchema`. See [Validation](validation.md).

## Several interchanges

To write another interchange to the same output, start it after ending the previous one, which must be complete including its trailer segment. A standard and version apply to one interchange only, so give them each time:

```java
writer.startInterchange(EDIStreamConstants.Standards.X12, "00501");
// Write ISA through IEA
writer.endInterchange();

writer.startInterchange(EDIStreamConstants.Standards.X12, "00501");
// Write ISA through IEA
writer.endInterchange();
```

The next interchange may have a different standard or version. A control schema that you set using `setControlSchema` remains in use until you replace it, so use `startInterchange()` without arguments for each interchange in that case.

## X12 Example
```java
package com.example;

import io.xlate.edi.stream.EDIOutputFactory;
import io.xlate.edi.stream.EDIStreamConstants;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamWriter;

public class WriteInterchangeAcknowledgement {

    public void writeAcknowledgement() throws EDIStreamException {
        // (1) Create an EDIOutputFactory
        EDIOutputFactory factory = EDIOutputFactory.newFactory();

        // (2) Optionally specify delimiters - here the given values are the same as default
        factory.setProperty(EDIStreamConstants.Delimiters.SEGMENT, '~');
        factory.setProperty(EDIStreamConstants.Delimiters.DATA_ELEMENT, '*');

        // Write each segment on a new line
        factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);

        // (3) Create an EDIStreamWriter. Any OutputStream may be used - here we are writing to the console
        EDIStreamWriter writer = factory.createEDIStreamWriter(System.out);

        // (4) Start the interchange, validated using the control schema for the version written in ISA12
        writer.startInterchange(EDIStreamConstants.Standards.X12, "00501");

        // (5) Write the three segments necessary for the interchange acknowledgement (ISA, TA1, IEA)
        writer.writeStartSegment("ISA")
              .writeElement("00")
              .writeElement("          ")
              .writeElement("00")
              .writeElement("          ")
              .writeElement("ZZ")
              .writeElement("ReceiverID     ")
              .writeElement("ZZ")
              .writeElement("Sender         ")
              .writeElement("200301")
              .writeElement("1430")
              .writeElement("^")
              .writeElement("00501")
              .writeElement("000000001")
              .writeElement("0")
              .writeElement("P")
              .writeElement(":")
              .writeEndSegment();

        writer.writeStartSegment("TA1")
              .writeElement("000000050")
              .writeElement("200229")
              .writeElement("1200")
              .writeElement("A")
              .writeElement("000")
              .writeEndSegment();

        writer.writeStartSegment("IEA")
              .writeElement("0")
              .writeElement("000000001")
              .writeEndSegment();

        // (6) End the interchange
        writer.endInterchange();

        // (7) Close the EDIStreamWriter. This must be done to ensure the output is written
        writer.close();
    }
}
```
## EDIFACT Example
```java
// (1) Create an EDIOutputFactory
EDIOutputFactory factory = EDIOutputFactory.newFactory();
int messageCount = 0; // Counter for the UNH/UNT messages contained in the interchange
int messageSegmentCount = 0; // Counter for the segments in a UNH/UNT message

// (2) Optionally specify delimiters - here the given values are the same as default
factory.setProperty(EDIStreamConstants.Delimiters.SEGMENT, '\'');
factory.setProperty(EDIStreamConstants.Delimiters.DATA_ELEMENT, '+');
factory.setProperty(EDIStreamConstants.Delimiters.COMPONENT_ELEMENT, ':');
factory.setProperty(EDIStreamConstants.Delimiters.RELEASE, '?');
factory.setProperty(EDIStreamConstants.Delimiters.REPETITION, ' ');

// Write each segment on a new line (optional)
// factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);

// (3) Create an EDIStreamWriter. Any OutputStream may be used - here we are writing to a file
OutputStream stream = new FileOutputStream("/tmp/edifact.out");
EDIStreamWriter writer = factory.createEDIStreamWriter(stream);

// (4) Start the interchange
writer.startInterchange(EDIStreamConstants.Standards.EDIFACT, "UNOC", "3");

// Optionally write a UNA segment. When delimiters are specified via the `EDIOutputFactory`'s
// properties, a UNA segment will be automatically written.
writer.writeStartSegment("UNA").writeEndSegment();

// (5) Write the beginning segment for the interchange.
writer.writeStartSegment("UNB");

// Writing composite elements is done by first starting the element,
// then writing the components. Finally, the element is ended.
writer.writeStartElement()
      .writeComponent("UNOC")
      .writeComponent("3")
      .endElement();

writer.writeStartElement()
      .writeComponent("0123456789012")
      .writeComponent("14")
      .endElement();

writer.writeStartElement()
      .writeComponent("0123456789012")
      .writeComponent("14")
      .endElement();

writer.writeStartElement()
      .writeComponent("200702")
      .writeComponent("0734")
      .endElement();

// A simple data element may be written with a single method call.
writer.writeElement("00000563");

// Complete the UNB segment
writer.writeEndSegment();

// (6) Write the message header segment
writer.writeStartSegment("UNH");
// Keep track of the message count for the UNZ trailer segment
messageCount++;
// Keep track of the segment count for this message
messageSegmentCount++;

writer.writeElement("0001");

writer.writeStartElement()
      .writeComponent("INVOIC")
      .writeComponent("D")
      .writeComponent("96A")
      .writeComponent("UN")
      .writeComponent("EAN008")
      .endElement();

writer.writeEndSegment();

// Begin Message BGM
writer.writeStartSegment("BGM");
messageSegmentCount++;
writer.writeElement("380");
writer.writeElement("1676245");
writer.writeElement("9");
writer.writeEndSegment();

// From Here do further INVOIC related segments like DTM and so on

// (7) Write the message trailer segment
writer.writeStartSegment("UNT")
      .writeElement(String.valueOf(++messageSegmentCount))
      .writeElement("0001")
      .writeEndSegment();

// (8) Write the message trailer segment
writer.writeStartSegment("UNZ")
      .writeElement(String.valueOf(messageCount))
      .writeElement("00000563")
      .writeEndSegment();

// (9) End the interchange
writer.endInterchange();

// (10) Close the EDIStreamWriter. This must be done to ensure the output is flushed and written
writer.close();
```

## Writer validation

When a control schema is in use, the writer validates the elements of the envelope segments against it as they are written. Elements within a transaction are validated against the transaction schema, and are not validated if you do not set one. A transaction schema has no effect without a control schema. Errors are thrown as `EDIValidationException`, or passed to an `EDIOutputErrorReporter` if one is registered. See [Error handling](errors.md).

## Output options

Output is controlled by properties on `EDIOutputFactory`, including `PRETTY_PRINT`, `TRUNCATE_EMPTY_ELEMENTS`, `FORMAT_ELEMENTS`, and the delimiter keys. See [Configuration](configuration.md#writer-properties).

## XML and JSON output

To write XML, wrap the writer with `EDIOutputFactory.createXMLStreamWriter`. See [XML](xml.md).

For the character set, see [Configuration](configuration.md#character-encoding).