# XML (StAX)

StAEDI can present EDI as the standard StAX XML interfaces, `XMLStreamReader` and `XMLStreamWriter`. Each interchange, group, transaction, loop, and segment appears as an XML element. Use the XML view when you want to process EDI with tools that already work on StAX streams, such as XSLT pipelines or XML-based mapping.

## Reading EDI as XML

Wrap an `EDIStreamReader` with `EDIInputFactory.createXMLStreamReader`:

```java
EDIInputFactory inputFactory = EDIInputFactory.newFactory();
EDIStreamReader reader = inputFactory.createEDIStreamReader(stream);

XMLStreamReader xml = inputFactory.createXMLStreamReader(reader);
while (xml.hasNext()) {
    xml.next();
    // Standard StAX processing
}
```

## Writing EDI from XML

Wrap an `EDIStreamWriter` with `EDIOutputFactory.createXMLStreamWriter`. Written XML is converted to EDI as it is produced:

```java
EDIOutputFactory outputFactory = EDIOutputFactory.newFactory();
EDIStreamWriter writer = outputFactory.createEDIStreamWriter(out);

XMLStreamWriter xmlOut = outputFactory.createXMLStreamWriter(writer);
```

The `INTERCHANGE` element starts and ends the interchange. Give it `standard` and `version` attributes to validate the envelope using the bundled control schema, as described in [The `INTERCHANGE` element](#the-interchange-element).

To continue writing after a value is rejected, see [Error handling](errors.md#writing-exceptions-and-the-error-reporter).

## The `INTERCHANGE` element

The reader adds the standard and version of the interchange to the `INTERCHANGE` element. They are the values from the interchange header, and a version with several components is separated by dots:

```xml
<l:INTERCHANGE standard="EDIFACT" version="UNOA.3" xmlns:l="urn:xlate.io:staedi:names:loops">
```

| Standard | Version | Example |
|----------|---------|---------|
| `X12` | `ISA12` | `00501` |
| `EDIFACT` | The components of `UNB01` | `UNOA.3` or `UNOA.4...02` |
| `TRADACOMS` | The components of `STX01` | `ANA.1` |

The writer uses the attributes in the same way as `startInterchange(standard, version...)` of `EDIStreamWriter`. See [Writing EDI](writing.md). There are some differences:

- The attributes are optional, but must be given together. Without them, the interchange starts as it does with `startInterchange()`.
- If you set a control schema using `setControlSchema`, it is used for every interchange and the attributes are ignored.
- If you started the interchange using the `EDIStreamWriter`, the element and its attributes have no effect. End the interchange with `endInterchange()` or `writeEndDocument()`.

Other attributes are not supported.

## Namespaces

Elements use the namespaces defined in `EDINamespaces`. The `INTERCHANGE` element always declares them. Set `XML_DECLARE_TRANSACTION_XMLNS` to also declare them on each `TRANSACTION` element. That is useful when you split the XML into one file per transaction and still need the namespaces.

## Properties

These properties change the XML produced by the reader:

- `XML_DECLARE_TRANSACTION_XMLNS`: declare namespaces on the `TRANSACTION` element
- `XML_WRAP_TRANSACTION_CONTENTS`: wrap the transaction body in a `<Standard>-<TransactionCode>-<Version>` element. An `XMLStreamException` is thrown when the code or version has characters that are not allowed in an XML name
- `XML_USE_SEGMENT_IMPLEMENTATION_CODES`: name segment elements by the `code` attribute in the implementation schema

Set them on the `EDIInputFactory` before creating the reader. See [Configuration](configuration.md#reader-properties-for-xml) for defaults and details.

## Validation

The XML view uses the same reader as the event API, so validation applies. Errors are reported as they are when reading events. See [Error handling](errors.md).
