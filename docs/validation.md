## Overview

Validation of EDI data is performed when reading or writing a stream of data using a schema object. All schemas are instantiated using a `SchemaFactory`, by providing an `InputStream` or `URL` to a schema definition declared using [EDI schema syntax](https://github.com/xlate/staedi/blob/master/src/main/resources/schema/EDISchema-v4.xsd) or a [Standard Exchange Format (SEF) file](sef.md). StAEDI supports two types of schemas - a control schema and a transaction schema.

### Loading and attaching a schema

Load a schema with `SchemaFactory`, from a `URL` or an `InputStream`. Then attach a transaction schema to the reader when the transaction starts:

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

Implementation schemas, such as HIPAA transaction sets, are created from the implementation guide, and you use them the same way.

### Control Schemas
Control schemas are used for handling the structural segments and elements of a message's envelop. That is, the interchange, group, and transaction header and trailer segments. Developers may provide their own control schemas or use those built in to StAEDI. When providing a custom control schema, it must be given to the `EDIStreamReader` or `EDIStreamWriter` prior to the start of an interchange.

### Transaction Schemas
Transaction schemas are used to validate the structure and content of a transaction/message. These are the segments and elements that occur _within_ the transaction/message envelop (i.e. ST/SE or UNH/UNT). Developers must always provide a customer transaction schema if required. When _reading_ EDI, the schema must be set on the `EDIStreamReader` only at the point in the stream where the message header is being handled. In the case of X12, this would be any time between the start of the `ST` segment and the end of the `ST` segment. When _writing_ EDI, the schema must be set on the `EDIStreamWriter` at any time. Developers are responsible for managing whether the writer's transaction schema is set to `null` or a non-`null` value. The writer will always use the transaction schema if configured, unless the client application is writing control segment known to the currently-active control schema.

### Schema Size Limits

Types are repeated everywhere a schema uses them, so a very small schema can describe a structure too large to hold in memory. Since 1.30.0, `createSchema` throws an `EDISchemaException` when a schema exceeds either of these limits:

| Content | Limit |
|---|---|
| Loops, segments, elements, and components, counted everywhere they are used | 250,000 |
| Levels of types within one another, including the transaction and its loops | 200 |

The first limit also applies separately to the content that StAEDI adds when reading a schema: the total `maxOccurs` of all `any` elements, positions skipped in an implementation, and the content of implementation types that do not declare a `sequence`. A type that contains itself always exceeds the second limit.

SEF files have [limits of their own](sef.md#size-limits).

Only load schemas from sources that you trust. A schema can include others by URL, and StAEDI opens those URLs.

## Behavior
Validation errors are reported as stream events when reading, and as `EDIValidationException` when writing. Error reporters can replace both behaviors. See [Error handling](errors.md) for the details.

## Standard Versus Implementation
Often when handling EDI, programs need to make the distinction between the _standard_ schema and an _implementation_ of that schema. For example, the standard may declare that a particular segment may occur five times whereas an implementation agreed upon by trading partners may further define that the same segment may only occur twice, and may even define the allowable values or elements that may be used in each occurrence.

StAEDI supports implementation schemas as an extension to a standard and requires that both are defined in the schema. For SEF files, see [SEF Schemas](sef.md). In a schema XML file, they are defined separately - [see example in one of StAEDI's test cases](https://github.com/xlate/staedi/blob/master/src/test/resources/x12/EDISchemaSegmentValidationImpl.xml). The information pertaining to the standard is defined by the `<transaction>` element whereas the implementation is defined by the `<implementation>` element that follows.

When defining an implementation of a segment or loop structure, the developer may either include or omit the structures components. If a component is omitted it is considered to be "not used" in that implementation.

Consider the following fictional segment definition and implementation.

```xml
<schema xmlns="http://xlate.io/EDISchema/v4">
  <transaction>
    <sequence>
      <segment type="S13" maxOccurs="5" />
    </sequence>
  </transaction>

  <implementation>
    <sequence>
      <!--
        When element S13-01 contains "ONE", this occurrence
        of S13 is used for validation.

        Element S13-02 has a minimum occurs of "1", which means it is required for this occurrence.
        Element S13-03 is not listed and would result in an error if found in the EDI data.
      -->
      <segment type="S13" discriminator="1">
        <sequence>
          <element position="1">
            <enumeration>
              <value>ONE</value>
            </enumeration>
          </element>
          <element position="2" minOccurs="1" />
        </sequence>
      </segment>
      <!--
        When element S13-01 contains "TWO", this occurrence
        of S13 is used for validation.

        Element S13-02 is optional.
        Element S13-03 is a required element in this occurrence.
      -->
      <segment type="S13" discriminator="1">
        <sequence>
          <element position="1">
            <enumeration>
              <value>TWO</value>
            </enumeration>
          </element>
          <element position="2" />
          <element position="3" minOccurs="1" />
        </sequence>
      </segment>
    </sequence>
  </implementation>

  <elementType name="E001" base="string" maxLength="5" />
  <elementType name="E002" base="string" maxLength="10" />

  <segmentType name="S13">
    <sequence>
      <element type="E001" />
      <element type="E002" />
      <element type="E001" />
    </sequence>
  </segmentType>
</schema>
```

A simple transaction containing a single segment (S13) is defined along with an implementation that allows for two occurrences. The differences between the two occurrences are noted in the comments of the schema.

The occurrences are differentiated using an element referenced by the `discriminator` attribute (the first position in the example). When using the `discriminator` attribute, the corresponding `element` _must_ contain an enumeration of values that uniquely identifies the segment/loop occurrence from its peers (segments/loops of the same type in the standard).

If an implementation of a loop, segment, composite, or element does not declare `minOccurs` or `maxOccurs`, the value is inherited from the standard. If the standard does not declare the same attributes, the defaults are `0` for `minOccurs` and `1` for `maxOccurs`.

## Lax Validation (since 1.6.0)
There may be times where you wish to relax validation for the content of some elements, but still ensure segments are received in the correct sequence. This is supported using the `any` schema element as a child of `compositeType` and `segmentType` definitions. When `any` is used in a `segmentType`, validation will succeed for any simple or composite element encountered in the segment while parsing (except for binary data). Similarly, when `any` is used in a `compositeType`, validation will success for any component element in the composite.

```xml
<elementType name="E0143" number="143" base="string" minLength="3" maxLength="3"/>
<elementType name="E0329" number="329" base="string" minLength="4" maxLength="9" />

<compositeType name="C900">
  <sequence>
    <element type="E0143" minOccurs="1" />
    <element type="E0329" />
    <!--
      Two (2) additional components MAY appear in C900 (maxOccurs = 2).
      The first component is REQUIRED due to 'minOccurs'
    -->
    <any minOccurs="1" maxOccurs="2" />
  </sequence>
<compositeType>

<segmentType name="FOO">
  <sequence>
    <element type="E0143" minOccurs="1" />
    <composite type="C900" />
    <!--
      Five (5) additional elements and/or composites MAY appear in segment FOO (maxOccurs = 5).
      None of the undefined elements are required (minOccurs = 0 by default)
    -->
    <any maxOccurs="5" />
  </sequence>
<segmentType>

<segmentType name="BAR">
  <sequence>
    <!--
      Twenty (20) elements and/or composites MAY appear in segment BAR (maxOccurs = 20).
      None of the undefined elements are required (minOccurs = 0 by default)
    -->
    <any maxOccurs="20" />
  </sequence>
<segmentType>
```
