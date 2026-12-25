# StAEDI Documentation

Guides for using StAEDI to read, write, and validate EDI in Java. For an overview, see the [project README](../README.md). The API reference is on [javadoc.io](https://javadoc.io/doc/io.xlate/staedi).

## Start here

- **[Getting Started](getting-started.md)**: requirements, installation, supported standards, and a first program

## Guides

- **[Reading EDI](reading.md)**: the event model, loops, binary data, filtering, and a worked example
- **[Writing EDI](writing.md)**: writing an interchange segment by segment, with X12 and EDIFACT examples
- **[Error Handling](errors.md)**: error events, error reporters, writer exceptions, and error types
- **[Validation](validation.md)**: schemas, control and transaction schemas, and implementation schemas
- **[SEF Schemas](sef.md)**: validating with Standard Exchange Format (SEF) files
- **[JSON Conversion](json-conversion.md)**: reading EDI as Jakarta JSON, javax JSON, or Jackson
- **[XML](xml.md)**: reading and writing EDI through StAX

## Reference

- **[Configuration](configuration.md)**: every reader and writer property, with defaults and character encoding
