# Configuration

Readers and writers are configured with properties set on their factory, before the reader or writer is created:

```java
EDIInputFactory factory = EDIInputFactory.newFactory();
factory.setProperty(EDIInputFactory.EDI_VALIDATE_CONTROL_CODE_VALUES, false);

EDIStreamReader reader = factory.createEDIStreamReader(stream);
```

Constants are defined on `EDIInputFactory`, `EDIOutputFactory`, and `EDIStreamConstants`. Each constant's Javadoc describes its behavior in more detail.

## Reader properties

Set on `EDIInputFactory`:

| Property | Default | Effect |
|----------|---------|--------|
| `EDI_VALIDATE_CONTROL_STRUCTURE` | `true` | Validates interchange, group, and transaction envelopes against a bundled control schema. When `false`, control structures, segments, elements, and codes are not validated unless you have set your own control schema with `setControlSchema`. |
| `EDI_VALIDATE_CONTROL_CODE_VALUES` | `true` | Checks code values in control segments (for example, `ST01`). Size and type checks still run when disabled. |
| `EDI_IGNORE_EXTRANEOUS_CHARACTERS` | `false` | Ignores control characters (0x00–0x1F and 0x7F) that are not delimiters. Since 1.13. |
| `EDI_NEST_HIERARCHICAL_LOOPS` | `true` | Nests loops according to the parent-child links in the schema (for example, the X12 `HL` segment). Since 1.18. |
| `EDI_TRIM_DISCRIMINATOR_VALUES` | `false` | Trims whitespace from values before matching them to loop and segment discriminators in an implementation schema. Since 1.25. |
| `EDI_ENABLE_LOOP_TEXT` | `true` | Deprecated. Allows `getText()` on group, transaction, and loop events. Use `getReferenceCode()` and `getSchemaTypeReference()` instead. Since 1.20. |

### Character encoding

Input is read as UTF-8 by default. To use another character set, pass its name to `createEDIStreamReader`. Names that return `true` from `Charset.isSupported` may be used:

```java
EDIStreamReader reader = factory.createEDIStreamReader(stream, "ISO-8859-1");
```

## Reader properties for XML

These apply to an `XMLStreamReader` created from an `EDIInputFactory` with `createXMLStreamReader`.

| Property | Default | Effect |
|----------|---------|--------|
| `XML_DECLARE_TRANSACTION_XMLNS` | `false` | Adds StAEDI namespace declarations to the `TRANSACTION` element, in addition to the `INTERCHANGE` element. The namespaces are defined in `EDINamespaces`. Useful when splitting the XML into one file per transaction. |
| `XML_WRAP_TRANSACTION_CONTENTS` | `false` | Wraps the body of each transaction in an element in the `LOOPS` namespace, named `<Standard>-<TransactionCode>-<Version>`. The header and trailer segments are not inside the wrapper. Since 1.16. |
| `XML_USE_SEGMENT_IMPLEMENTATION_CODES` | `false` | Names segment elements by the `code` attribute in the implementation schema. Since 1.21. |

## Reader properties for JSON

These apply to parsers created with `createJsonParser`:

| Property | Default | Effect |
|----------|---------|--------|
| `JSON_NULL_EMPTY_ELEMENTS` | `false` | Represents empty simple elements as JSON `null`. Since 1.14. |
| `JSON_OBJECT_ELEMENTS` | `false` | Represents simple elements as JSON objects rather than primitive values. Since 1.14. |

## Writer properties

Set on `EDIOutputFactory`:

| Property | Default | Effect |
|----------|---------|--------|
| `EDIOutputFactory.PRETTY_PRINT` | `false` | Writes a line separator (from the `line.separator` system property) after each segment terminator. |
| `EDIOutputFactory.TRUNCATE_EMPTY_ELEMENTS` | `false` | Omits empty trailing elements and components. For example, `SEG*E1*****~` becomes `SEG*E1~`. |
| `EDIOutputFactory.FORMAT_ELEMENTS` | `false` | Pads elements to the minimum length given by the schema. Requires a schema. Elements are validated after they are padded, so a short value is not an error if it is valid once padded. For example, a value of `VALUE` with a minimum length of 10 is written as `VALUE` followed by five spaces. See [Formatting elements](#formatting-elements). Since 1.11. |
| `EDIOutputFactory.EDI_VALIDATE_CONTROL_STRUCTURE` | `false` | Validates interchange, group, and transaction envelopes against a bundled control schema, selected using the version in the interchange header. Header elements up to the version are validated after they are written. Ignored when you set your own control schema with `setControlSchema`. See [Writing EDI](writing.md#control-schemas). Since 1.29. |

### Formatting elements

When `FORMAT_ELEMENTS` is enabled and a schema is set, text written with `writeElementData` is held until the element or component ends. It is then padded, validated, and written. This includes elements written using an `XMLStreamWriter`. If validation throws an exception, the value is not written.

Some elements are written without being padded:

- **Dates:** a date is validated, but never padded.
- **Elements with lengths that depend on a version not yet known:** these are validated as written when the segment ends. In the X12 control segments this applies only to `GS04`, which is written before the version in `GS08`. It is a date, so it would not be padded in any case.
- **Elements of the interchange header up to the version, when the writer selects the control schema:** with `EDI_VALIDATE_CONTROL_STRUCTURE`, the schema is not known until the version is written. This applies to X12 `ISA01` to `ISA12`, EDIFACT `UNB01`, and TRADACOMS `STX01`, which are validated as written. Later elements of the header are padded.
- **Elements at or before a discriminator:** when an implementation schema uses an element to select a segment or loop, that element and those before it in the segment. The values of these elements are not validated.

### Delimiters

Set the delimiters for the output with these keys on `EDIOutputFactory`:

- `EDIStreamConstants.Delimiters.SEGMENT`
- `EDIStreamConstants.Delimiters.DATA_ELEMENT`
- `EDIStreamConstants.Delimiters.COMPONENT_ELEMENT`
- `EDIStreamConstants.Delimiters.REPETITION` (when the interchange version supports it)
- `EDIStreamConstants.Delimiters.DECIMAL` (EDIFACT only)
- `EDIStreamConstants.Delimiters.RELEASE` (when the interchange version supports it)

When writing EDIFACT and any delimiter is set, the writer also writes a `UNA` segment. Delimiters that are not set use their defaults.

```java
EDIOutputFactory factory = EDIOutputFactory.newFactory();
factory.setProperty(EDIStreamConstants.Delimiters.SEGMENT, '~');
factory.setProperty(EDIStreamConstants.Delimiters.DATA_ELEMENT, '*');
factory.setProperty(EDIOutputFactory.PRETTY_PRINT, true);
```

### Character encoding

Output is written as UTF-8 by default. To use another character set, pass its name to `createEDIStreamWriter`:

```java
EDIStreamWriter writer = factory.createEDIStreamWriter(stream, "ISO-8859-1");
```
