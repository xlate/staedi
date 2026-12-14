/**
 * Streaming readers and writers for X12, EDIFACT, and TRADACOMS.
 *
 * <p>
 * The API follows the conventions of StAX. Create an {@link io.xlate.edi.stream.EDIInputFactory}
 * or {@link io.xlate.edi.stream.EDIOutputFactory} with its {@code newFactory()} method, configure
 * it with properties, and then create an {@link io.xlate.edi.stream.EDIStreamReader} or
 * {@link io.xlate.edi.stream.EDIStreamWriter} for an {@code InputStream} or {@code OutputStream}.
 *
 * <p>
 * A reader is pulled forward one event at a time with {@link io.xlate.edi.stream.EDIStreamReader#next()}.
 * Validation problems appear as error events, or are passed to an
 * {@link io.xlate.edi.stream.EDIInputErrorReporter} when one is registered. A writer reports problems to an
 * {@link io.xlate.edi.stream.EDIOutputErrorReporter} or throws an
 * {@link io.xlate.edi.stream.EDIValidationException}.
 *
 * <p>
 * Reader and writer properties are listed in the
 * <a href="https://github.com/xlate/staedi/blob/master/docs/configuration.md">configuration reference</a>.
 * Usage guides are in the <a href="https://github.com/xlate/staedi/blob/master/docs/README.md">documentation</a>.
 */
package io.xlate.edi.stream;
