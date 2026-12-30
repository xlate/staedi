# Getting Started

This guide covers adding StAEDI to a project and reading your first interchange. For an overview of the library, see the [project README](../README.md).

## Requirements

- Java 8 or later
- The JSON integrations are optional. Add the library you plan to use to your classpath:
  - `jakarta.json:jakarta.json-api` for Jakarta JSON Processing (JSR-374)
  - `javax.json:javax.json-api` for the JSR-353 API
  - `com.fasterxml.jackson.core:jackson-core` for Jackson

StAEDI is also a JPMS module named `io.xlate.staedi`.

## Installation

Add the dependency to your Maven project:

```xml
<dependency>
  <groupId>io.xlate</groupId>
  <artifactId>staedi</artifactId>
  <version>1.29.1</version>
</dependency>
```

The [Maven Central badge](https://central.sonatype.com/artifact/io.xlate/staedi) on the README shows the latest version.

## Supported standards

StAEDI bundles control schemas for the following standards and versions. The reader selects the correct control schema from the interchange header, so you don't need to specify one when reading. When writing, [give the standard and version](writing.md#control-schemas) when starting the interchange.

| Standard | Versions | Control schema |
|----------|----------|----------------|
| X12 | `00200`, `00402`, `00704` | Bundled |
| EDIFACT | Syntax versions 1–3, `4.00`, `4.01`, `4.02` | Bundled |
| TRADACOMS | Version `1` (all versions) | Bundled |

Transaction and message schemas (for example, an X12 `810` or a HIPAA `837` implementation) are not bundled. You supply them as described in [Validation](validation.md).

## Reading your first interchange

This program prints the sender and the start of each transaction in an X12 file:

```java
import java.io.FileInputStream;
import java.io.InputStream;

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamReader;

public class FirstRead {
    public static void main(String[] args) throws Exception {
        EDIInputFactory factory = EDIInputFactory.newFactory();

        try (InputStream stream = new FileInputStream(args[0]);
             EDIStreamReader reader = factory.createEDIStreamReader(stream)) {

            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();

                if (event == EDIStreamEvent.START_INTERCHANGE) {
                    System.out.println("Standard: " + reader.getStandard());
                } else if (event == EDIStreamEvent.START_TRANSACTION) {
                    System.out.println("Transaction started");
                } else if (event == EDIStreamEvent.SEGMENT_ERROR
                        || event == EDIStreamEvent.ELEMENT_OCCURRENCE_ERROR
                        || event == EDIStreamEvent.ELEMENT_DATA_ERROR) {
                    System.out.println("Problem: " + reader.getErrorType());
                }
            }
        }
    }
}
```

`EDIStreamReader` implements `Closeable`, so try-with-resources closes it along with the underlying stream.

## Next steps

- [Reading EDI](reading.md): the event model, loops, binary data, and filtering
- [Writing EDI](writing.md): generating an interchange
- [Error handling](errors.md): what happens when the data is invalid
- [Configuration](configuration.md): reader and writer properties
