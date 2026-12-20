/**
 * StAEDI is a streaming API for reading, writing, and validating EDI documents in Java.
 *
 * <p>
 * The module supports X12, EDIFACT, and TRADACOMS. Its API is organized into three exported packages:
 * <ul>
 * <li>{@code io.xlate.edi.stream}: streaming readers and writers, created from factories in the StAX style.</li>
 * <li>{@code io.xlate.edi.schema}: schemas that validate interchanges, groups, and transactions.</li>
 * <li>{@code io.xlate.edi.schema.implementation}: implementation schemas that add trading-partner rules
 * to a standard transaction schema.</li>
 * </ul>
 *
 * <p>
 * The module requires {@code java.xml} transitively because the public API exposes
 * {@code javax.xml.stream} types, such as {@code XMLStreamException} and {@code XMLStreamReader}.
 * Modules that read or write EDI through this API therefore see {@code java.xml} without declaring it.
 *
 * @author Michael Edgar
 * @see <a href="https://github.com/xlate/staedi" target="_blank">StAEDI on GitHub</a>
 */
module io.xlate.staedi {
    requires java.base;
    requires java.logging;
    requires transitive java.xml;

    exports io.xlate.edi.schema;
    exports io.xlate.edi.schema.implementation;
    exports io.xlate.edi.stream;
}
