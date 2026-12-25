# StAEDI - Streaming API for EDI

![Build](https://github.com/xlate/staedi/actions/workflows/build.yml/badge.svg?branch=master) [![Coverage](https://sonarcloud.io/api/project_badges/measure?project=xlate_staedi&metric=coverage)](https://sonarcloud.io/summary/new_code?id=xlate_staedi) [![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=xlate_staedi&metric=alert_status)](https://sonarcloud.io/dashboard?id=xlate_staedi) [![Join the chat at https://gitter.im/xlate/staedi](https://badges.gitter.im/xlate/staedi.svg)](https://gitter.im/xlate/staedi?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge&utm_content=badge) [![Maven Central](https://img.shields.io/maven-central/v/io.xlate/staedi)](https://central.sonatype.com/artifact/io.xlate/staedi) [![javadoc](https://javadoc.io/badge2/io.xlate/staedi/javadoc.svg)](https://javadoc.io/doc/io.xlate/staedi)

StAEDI is a streaming API for reading, writing, and validating EDI in Java. It follows the conventions of StAX, the streaming XML API in the Java standard library: a pull-based reader that emits events as it moves through the document, and a writer that emits segments and elements as you call it.

[Documentation](docs/README.md) | [Javadoc](https://javadoc.io/doc/io.xlate/staedi) | [Support](#support)

## Features

- **Standards:** X12, EDIFACT, and TRADACOMS, including the X12 `ISX` interchange header (release character, version `007040` and later)
- **Streaming reads:** process an interchange as a sequence of events (start and end of interchange, group, transaction, loop, segment, composite, and element) without loading it into memory
- **Streaming writes:** generate an interchange segment by segment, with optional validation against a schema
- **Validation:** control structures are validated out of the box. Standard rules (segment occurrence, element type and length, code values) and implementation rules (for example, HIPAA) are applied when you supply a schema
- **Error reporting:** every validation problem is reported with a type, a location, and a reference to the schema rule it violated
- **Filtering:** wrap a reader in a filter to pass through only the events you need
- **Standard Java interfaces:** read and write EDI through StAX (`XMLStreamReader` and `XMLStreamWriter`), or read it as JSON through Jakarta JSON Processing, javax JSON, or Jackson

## Installation

StAEDI requires Java 8 or later.

```xml
<dependency>
  <groupId>io.xlate</groupId>
  <artifactId>staedi</artifactId>
  <version>1.28.1</version>
</dependency>
```

Check the [Maven Central badge](https://central.sonatype.com/artifact/io.xlate/staedi) for the latest version. The [Getting Started](docs/getting-started.md) guide lists the supported standards and the optional JSON libraries.

## Quick Start

Input is read as a sequence of events from `EDIStreamReader`:

```java
EDIInputFactory factory = EDIInputFactory.newFactory();

try (InputStream stream = new FileInputStream("interchange.edi");
     EDIStreamReader reader = factory.createEDIStreamReader(stream)) {

    while (reader.hasNext()) {
        switch (reader.next()) {
        case START_INTERCHANGE:
            String standard = reader.getStandard(); // "X12", "EDIFACT", or "TRADACOMS"
            break;
        case ELEMENT_DATA:
            String data = reader.getText();
            break;
        default:
            break;
        }
    }
}
```

## Documentation

- [Getting Started](docs/getting-started.md): requirements, installation, and a first program
- [Reading EDI](docs/reading.md): the event model, loops, binary data, and filtering
- [Writing EDI](docs/writing.md): generating interchanges, with X12 and EDIFACT examples
- [Error Handling](docs/errors.md): error events, error reporters, and exceptions
- [Validation](docs/validation.md): transaction and implementation schemas
- [SEF Schemas](docs/sef.md): validating with Standard Exchange Format (SEF) files
- [JSON Conversion](docs/json-conversion.md): reading EDI as Jakarta JSON, javax JSON, or Jackson
- [XML](docs/xml.md): reading and writing EDI through StAX
- [Configuration](docs/configuration.md): every reader and writer property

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
