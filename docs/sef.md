# SEF Schemas

Since 1.30.0, StAEDI can use a Standard Exchange Format (SEF) file as a transaction schema. SEF is a text format that EDI tools use to exchange standards and implementation guides. If a trading partner gives you a `.sef` file, you can validate against it without writing an XML schema.

> SEF support is experimental. How SEF files are converted to schemas, and the errors reported when using them, may change in a later release. Please report any problems you find.

StAEDI reads X12 and EDIFACT files as described by [version 1.61 of the SEF specification](https://www.xmlconverters.com/standards/sef/sef161.pdf).

## Loading a SEF file

Use `SchemaFactory`, the same as for an XML schema. The format is detected from the content, so the file name does not matter:

```java
SchemaFactory schemaFactory = SchemaFactory.newFactory();
Schema transactionSchema = schemaFactory.createSchema(new URL("file:/path/to/850.sef"));
```

Then set the schema on the reader or writer as described in [Validation](validation.md#loading-and-attaching-a-schema).

If the file can't be read, `createSchema` throws an `EDISchemaException`. For a problem within a SEF record, the message gives the line and column.

### Files with several transactions

A SEF file can define several transactions, but a `Schema` holds only one. Pass the transaction type to select it. The type is the value of `ST01` for X12 (such as `850`) or the message type for EDIFACT (such as `ORDERS`).

The reader provides the type of the current transaction from the `START_TRANSACTION` event onward:

```java
URL location = new URL("file:/path/to/guide.sef");
Map<String, Schema> schemas = new HashMap<>();

while (reader.hasNext()) {
    switch (reader.next()) {
    case START_TRANSACTION:
        String type = reader.getTransactionType();
        Schema schema = schemas.get(type);

        if (schema == null) {
            schema = schemaFactory.createSchema(location, type);
            schemas.put(type, schema);
        }

        reader.setTransactionSchema(schema);
        break;
    // ...
    }
}
```

Each call to `createSchema` reads the whole file, so keep the schemas you create, as this example does.

`createSchema` throws an `EDISchemaException` if the file does not define the type, or if it defines several transactions and you do not give a type. The type is ignored for XML schemas.

The type alone does not distinguish guides for the same transaction. For example, `ST01` is `837` for both professional and institutional claims. Use a separate file for each guide, and choose the file with `reader.getTransactionVersionString()` or another value that identifies the guide.

## What is validated

A SEF file for an implementation guide holds both the standard and the changes that the guide makes to it. StAEDI reads these as a [standard and an implementation](validation.md#standard-versus-implementation):

| SEF content | Used for |
|---|---|
| Segments, loops, and their order, requirement, and repeat counts | Standard and implementation |
| Element types, lengths, dictionary codes, and syntax rules | Standard |
| "Not used" (`.`) and "must be used" (`!`) markings | Implementation |
| Masks, which change a segment or composite at one location | Implementation |
| Code sets for a location | Implementation |
| Changed element lengths | Implementation |

If the file makes no such changes, the schema has no implementation, and `Schema.getImplementation()` returns `null`.

### Repeated loops and segments

Guides often define the same loop several times in a row, for example one `NM1` loop for the submitter and another for the receiver. In the standard, StAEDI merges them into a single loop. In the implementation, each stays separate and is identified by the first element that has different codes in each definition, such as `NM101`.

If no element has distinct codes, StAEDI can't tell the definitions apart. It validates them against the standard only, and logs a warning.

A mandatory element is preferred. If only an optional element has distinct codes, data without that element does not match any of the definitions, and is reported as `IMPLEMENTATION_UNUSED_SEGMENT_PRESENT`.

### Loop names

`reader.getReferenceCode()` returns the name of a loop:

- When the file names the loop, that name is used, such as `2010AA`.
- Otherwise, the name comes from the first segment, such as `N1_LOOP`.
- Repeated loops without names are numbered in the order they are defined, such as `N1_LOOP-1` and `N1_LOOP-2`.

If a name taken from the first segment is needed elsewhere in the transaction, a suffix such as `_2` is added. When the file gives several loops the same name, a suffix is added only if the schema has no implementation. Otherwise, each of the loops has the name given by the file.

### HL loops

Guides usually nest the `HL` loops for each level, but X12 defines a single `HL` loop. StAEDI reads nested `HL` loops as definitions of that one loop. When reading, the loops are nested again using the parent given in `HL02`. To turn this off, see `EDI_NEST_HIERARCHICAL_LOOPS` in [Configuration](configuration.md).

## Limitations

These parts of a guide are not enforced. StAEDI logs a warning when a file contains them:

- Value lists attached to elements (`.VALREFS`)
- Semantic rules (`.SEMREFS`)
- "Not used" markings on mandatory segments and loops (see [below](#mandatory-segments-marked-as-not-used))

These are not enforced, and no warning is logged:

- **"Not used" markings on mandatory elements and composites:** the element is still required, and accepted when present. To make it not used, change `M` to `O` in your copy of the SEF file, such as `[.1,O]`, or use `#O` rather than `#` in a mask.
- **Value lists that no element refers to** (`.VALLISTS` without `.VALREFS`).
- **Recommended, not recommended, and dependent markings** (`$`, `-`, and `&`): the item is treated as an ordinary part of the standard.
- **Element repeat counts for one location:** the highest count that the guide allows for the element anywhere the segment is used applies everywhere. A count that the guide lowers has no effect.
- **Codes for numeric, date, and time elements:** the type and length are validated, but the value is not compared to the codes.
- **Mandatory `HL` levels within an optional level:** the nested level is treated as optional.

Names, descriptions, and notes (`.TEXT` sections) are not read.

Fixed-length, GENCOD, and TRADACOMS files are rejected with an `EDISchemaException`.

### Size limits

A very small SEF file can describe a structure too large to hold in memory. `createSchema` throws an `EDISchemaException` when a file exceeds any of these limits:

| Content | Limit |
|---|---|
| Loops, segments, elements, and components in the transaction, counted everywhere they are used | 250,000 |
| Codes for all elements in the transaction, including those copied from one code set to another | 500,000 |
| Comparisons made to merge [repeated loops and segments](#repeated-loops-and-segments) and tell them apart | 50,000,000 |
| Elements in a segment or composite that uses a repeating pattern | 999 |
| Values made by combining the parts of a code, or codes in one range | 100,000 |
| Levels of nested loops, or of nested repeating patterns | 100 |
| Characters in the identifier of a transaction, segment, composite, or element | 255 |

Repeated loops and segments that can't be told apart are counted again, because the implementation has a copy of the standard for them. Codes are counted when they are read and again when complete values are made from them. A code of 32 or more characters counts as more than one. There is no limit on the size of the file itself, so check the size before loading a file from a source that you do not trust.

### Mandatory segments marked as not used

A guide can mark a segment as not used even though the standard makes it mandatory. For example, `[.TD1,M]` in the `.SETS` section means that `TD1` is mandatory (`M`) in the standard, but the guide does not use it (`.`). StAEDI follows the standard and ignores the "not used" marking. The same applies to loops.

If your guide does this:

- Data **without** the segment, as the guide intends, is reported as an error: `MANDATORY_SEGMENT_MISSING`.
- Data **with** the segment is accepted, although the guide says not to send it.

When the schema is loaded, StAEDI logs a warning that names each segment or loop affected. Those within [repeated loops that can't be told apart](#repeated-loops-and-segments) are not named, because only the standard is used for them. To accept data without the segment, change `M` to `O` in your copy of the SEF file: `[.TD1,O]`. Data with the segment is then reported as `IMPLEMENTATION_UNUSED_SEGMENT_PRESENT`.

### Differences from the published standard

The standard that StAEDI builds may differ from the published one, because it contains only what the file provides:

- It allows any code, length, or repeat count that the guide allows, even where the published standard does not.
- Segments that the guide leaves out, rather than marking as not used, are unknown. They are reported as `SEGMENT_NOT_IN_DEFINED_TRANSACTION_SET`.
- The maximum for repeated loops is the total of the maximums in the guide, which may be lower than the published maximum.

This matters if you use the errors to decide whether data violates the standard or only the guide, for example when you create a 999 acknowledgment. If you need that distinction to be exact, use an XML schema that defines both.
