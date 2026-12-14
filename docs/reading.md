# Reading EDI

This guide assumes you know basic EDI structures and terminology.

Reading with StAEDI produces a stream of events that represent the data in an EDI document. You pull events from an `EDIStreamReader` in a loop, so the whole document never has to be held in memory.

## Event model

Input is delivered as a sequence of events from `EDIStreamReader`. In addition to segment and element events, the looping and nested structure of the document is represented by derived events:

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

![Event flow of an EDI interchange](../staedi_events.png)

A basic read loop looks like this:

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

Errors appear in this same stream as error events. See [Error handling](errors.md).

## Hierarchical loops

For X12 documents with hierarchical structures, such as the `HL` segment in HIPAA 837 transactions, the reader nests loops according to the parent-child relationships in the schema. This is controlled by `EDIInputFactory.EDI_NEST_HIERARCHICAL_LOOPS`, which is enabled by default. See [Configuration](configuration.md).

## Binary segments

X12 binary segments (`BIN`) carry a length followed by raw data. When the reader reaches the length element, read it, pass it to `setBinaryDataLength`, and then read the `ELEMENT_DATA_BINARY` event:

```java
if (reader.getEventType() == EDIStreamEvent.START_SEGMENT && "BIN".equals(reader.getText())) {
    reader.next();
    reader.setBinaryDataLength(Long.parseLong(reader.getText()));
    reader.next(); // ELEMENT_DATA_BINARY
    InputStream binary = reader.getBinaryData();
}
```

## Filtering events

`EDIInputFactory.createFilteredReader` wraps a reader in a filter. The filter's `accept` method is called for each event, and returns `true` to pass the event through. The filter must not change the reader's state.

```java
EDIStreamReader filtered = factory.createFilteredReader(reader,
        r -> r.getEventType() != EDIStreamEvent.ELEMENT_DATA_BINARY);
```

## Worked example: interchange acknowledgement

Suppose we have a very simple example of an X12 interchange acknowledgement.
```
ISA*00*          *00*          *ZZ*Receiver       *ZZ*Sender         *200301*1430*^*00501*000000001*0*P*:~
TA1*000000050*200229*1200*A*000~
IEA*1*000000001~
```
To retrieve the acknowledgement status from the file (elements TA104 and TA105), a basic program using StAEDI could be as follows.
```java
package com.example;

import java.io.FileInputStream;
import java.io.InputStream;

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;

public class ReadInterchangeAcknowledgementTest {

    public boolean isAcknowledgementSuccess() throws Exception {
        EDIInputFactory factory = EDIInputFactory.newFactory();
        String ta104 = null;
        String ta105 = null;

        /* (1) Open the EDI file - any InputStream can be used. */
        try (InputStream stream = new FileInputStream("x12_interchange_ack.txt")) {
            /* (2) Create a new EDIStreamReader */
            EDIStreamReader reader = factory.createEDIStreamReader(stream);
            EDIStreamEvent event;
            String segment = null;

            /* (3) Loop over the reader's events */
            while (reader.hasNext()) {
                event = reader.next();

                if (event == EDIStreamEvent.START_SEGMENT) {
                    /* (4)
                     * Each time a segment is encountered, save the
                     * segment tag in a local variable */
                    segment = reader.getText();
                } else if (event == EDIStreamEvent.ELEMENT_DATA) {
                    if ("TA1".equals(segment)) {
                        /* (5)
                         * When reading element data, if the current
                         * segment is TA1 and the current element is
                         * in either position 4 or 5, save the element
                         * data in a local variable */
                        if (reader.getLocation().getElementPosition() == 4) {
                            ta104 = reader.getText();
                        } else if (reader.getLocation().getElementPosition() == 5) {
                            ta105 = reader.getText();
                        }
                    }
                }
            }
        }

        return "A".equals(ta104) && "000".equals(ta105);
    }
}
```
In this example, the code is focused on retrieving only two elements from the EDI data (TA104 and TA105) and
ultimately testing whether they contain specific values.
