/**
 * Schemas that describe the structure and content of EDI interchanges, groups, and transactions.
 *
 * <p>
 * Use {@link io.xlate.edi.schema.SchemaFactory} to load a schema written in the EDI Schema format from a
 * {@code URL} or {@code InputStream}, or to get one of the control schemas bundled with the library.
 * A control schema validates the interchange and group envelopes. A transaction schema validates the
 * segments and loops inside a transaction. Attach schemas to a reader or writer with the
 * {@code setControlSchema} and {@code setTransactionSchema} methods.
 *
 * <p>
 * Implementation schemas, which add trading-partner rules to a standard, are in
 * {@link io.xlate.edi.schema.implementation}.
 *
 * <p>
 * The schema format is described in the <a href="https://github.com/xlate/staedi/blob/master/docs/validation.md">validation guide</a>.
 */
package io.xlate.edi.schema;
