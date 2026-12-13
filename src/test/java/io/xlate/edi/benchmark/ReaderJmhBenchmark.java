package io.xlate.edi.benchmark;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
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

import io.xlate.edi.stream.EDIInputFactory;
import io.xlate.edi.stream.EDIStreamException;
import io.xlate.edi.stream.EDIStreamReader;

/**
 * JMH benchmark for the streaming reader. Not run by Surefire (the class name
 * does not end in "Test"). To run it:
 *
 * <pre>
 * mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=cp.txt -Dmdep.includeScope=test
 * java -cp target/classes:target/test-classes:$(cat cp.txt) org.openjdk.jmh.Main ReaderJmhBenchmark
 * </pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class ReaderJmhBenchmark {

    @Param({ "/benchmark/x12-837-005010X222.edi", "/benchmark/edifact-invoic-d93a.edi" })
    public String resource;

    /** Number of times the resource is repeated in each input. */
    @Param({ "2000" })
    public int repetitions;

    private byte[] input;
    private EDIInputFactory factory;

    @Setup(Level.Trial)
    public void setUp() throws IOException {
        input = repeat(load(resource), repetitions);
        factory = EDIInputFactory.newFactory();
    }

    /**
     * Reads every event in the input and returns the count so the JIT cannot
     * eliminate the work.
     */
    @Benchmark
    public long readAllEvents() throws IOException, EDIStreamException {
        return countEvents(factory, input);
    }

    static long countEvents(EDIInputFactory factory, byte[] input) throws IOException, EDIStreamException {
        long count = 0;
        EDIStreamReader reader = factory.createEDIStreamReader(new ByteArrayInputStream(input));
        try {
            while (reader.hasNext()) {
                reader.next();
                count++;
            }
        } finally {
            reader.close();
        }
        return count;
    }

    static byte[] load(String resource) throws IOException {
        try (InputStream in = ReaderJmhBenchmark.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Resource not found: " + resource);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    static byte[] repeat(byte[] source, int times) {
        byte[] result = new byte[source.length * times];
        for (int i = 0; i < times; i++) {
            System.arraycopy(source, 0, result, i * source.length, source.length);
        }
        return result;
    }
}
