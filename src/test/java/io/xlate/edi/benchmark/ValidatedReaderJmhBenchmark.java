package io.xlate.edi.benchmark;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import io.xlate.edi.schema.EDISchemaException;
import io.xlate.edi.schema.Schema;
import io.xlate.edi.schema.SchemaFactory;
import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamEvent;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;

/**
 * JMH benchmark for the streaming reader with element validation. Each ALP
 * segment is validated against the element types in
 * {@code benchmark/EDISchemaSupplementaryCharacters.xml}. The {@code text} parameter
 * selects the character repertoire of the values:
 *
 * <ul>
 * <li>{@code ascii}: ASCII letters and digits only</li>
 * <li>{@code bmp}: non-ASCII characters at or below U+FFFF</li>
 * <li>{@code supplementary}: characters above U+FFFF (surrogate pairs)</li>
 * </ul>
 *
 * The {@code supplementary} input cannot be read by versions of the library
 * that predate the supplementary character support.
 *
 * Not run by Surefire. To run it:
 *
 * <pre>
 * mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=cp.txt -Dmdep.includeScope=test
 * java -cp target/classes:target/test-classes:$(cat cp.txt) org.openjdk.jmh.Main ValidatedReaderJmhBenchmark
 * </pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class ValidatedReaderJmhBenchmark {

    static final String SCHEMA = "/benchmark/EDISchemaSupplementaryCharacters.xml";

    private static final String ISA_GS_ST = "ISA*00*    ..    *00*    ..    *ZZ*ReceiverID     *ZZ*Sender         *050812*1953*^*00501*508121953*0*P*:~"
            + "GS*FA*Sender*ReceiverID*20050812*1953*1*X*005010~"
            + "ST*850*0001~";

    @Param({ "ascii", "bmp", "supplementary" })
    public String text;

    /** Number of ALP segments in the input. */
    @Param({ "20000" })
    public int segments;

    private byte[] input;
    private Schema schema;
    private EDIInputFactory factory;

    @Setup(Level.Trial)
    public void setUp() throws IOException, EDISchemaException, EDIStreamException {
        schema = SchemaFactory.newFactory().createSchema(getClass().getResource(SCHEMA));
        factory = EDIInputFactory.newFactory();
        input = interchange(segments, values(text)).getBytes(StandardCharsets.UTF_8);

        // Measure only valid input: fail the trial if any element is rejected
        long[] check = readValidated(factory, input, schema);
        if (check[1] != 0) {
            throw new IllegalStateException(text + " input has " + check[1] + " validation errors");
        }
    }

    /**
     * Reads every event and validates each element. Returns the event count and
     * the validation error count so the JIT cannot eliminate the work.
     */
    @Benchmark
    public long[] readValidatedAlpSegments() throws IOException, EDIStreamException {
        return readValidated(factory, input, schema);
    }

    static long[] readValidated(EDIInputFactory factory, byte[] input, Schema schema) throws EDIStreamException, IOException {
        long[] result = new long[2];
        EDIStreamReader reader = factory.createEDIStreamReader(new ByteArrayInputStream(input));
        try {
            while (reader.hasNext()) {
                EDIStreamEvent event = reader.next();
                result[0]++;

                if (event == EDIStreamEvent.START_TRANSACTION) {
                    reader.setTransactionSchema(schema);
                } else if (event.isError()) {
                    result[1]++;
                }
            }
        } finally {
            reader.close();
        }
        return result;
    }

    /** Values for the three ALP elements: an(1-3), a(1-5), an(2-4). */
    static String[] values(String text) {
        switch (text) {
        case "ascii":
            return new String[] { "ABC", "ABCDE", "XY" };
        case "bmp":
            return new String[] { "É€ç", "éÇàbC", "€€" };
        case "supplementary":
            return new String[] { "𝐀𝐁𝐂",
                                  "𝐀𝐁𝐂𝐃𝐄",
                                  "𝐀𝐁" };
        default:
            throw new IllegalArgumentException(text);
        }
    }

    static String interchange(int segments, String[] values) {
        StringBuilder edi = new StringBuilder(ISA_GS_ST);
        String alp = "ALP*" + values[0] + "*" + values[1] + "*" + values[2] + "~";

        for (int i = 0; i < segments; i++) {
            edi.append(alp);
        }

        // SE01 counts the segments from ST through SE inclusive
        edi.append("SE*").append(segments + 2).append("*0001~GE*1*1~IEA*1*508121953~");
        return edi.toString();
    }
}
