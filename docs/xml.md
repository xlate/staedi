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

To continue writing after a value is rejected, see [Error handling](errors.md#writing-exceptions-and-the-error-reporter).

## Namespaces

Elements use the namespaces defined in `EDINamespaces`. The `INTERCHANGE` element always declares them. Set `XML_DECLARE_TRANSACTION_XMLNS` to also declare them on each `TRANSACTION` element. That is useful when you split the XML into one file per transaction and still need the namespaces.

## Properties

These properties change the XML produced by the reader:

- `XML_DECLARE_TRANSACTION_XMLNS`: declare namespaces on the `TRANSACTION` element
- `XML_WRAP_TRANSACTION_CONTENTS`: wrap the transaction body in a `<Standard>-<TransactionCode>-<Version>` element
- `XML_USE_SEGMENT_IMPLEMENTATION_CODES`: name segment elements by the `code` attribute in the implementation schema

Set them on the `EDIInputFactory` before creating the reader. See [Configuration](configuration.md#reader-properties-for-xml) for defaults and details.

## Validation

The XML view uses the same reader as the event API, so validation applies. Errors are reported as they are when reading events. See [Error handling](errors.md).
