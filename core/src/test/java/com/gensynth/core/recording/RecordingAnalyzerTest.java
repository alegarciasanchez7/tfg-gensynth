package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * The Analysis of a recording: totals, messages over time and the values of each kind of variable.
 */
public class RecordingAnalyzerTest {

    private static final double DELTA = 1e-9;
    private final RecordingCodec codec = new RecordingCodec();
    private Path folder;
    private ReplayService service;

    @Before
    public void setUp() throws IOException {
        folder = Files.createTempDirectory("gensynth-analysis-");
        service = new ReplayService(folder.resolve("cache"), codec);
    }

    @After
    public void tearDown() {
        service.close();
    }

    private ObjectNode header() {
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.putArray("results").add("sent").add("failed").add("dropped");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Buses");
        ArrayNode flows = header.putArray("flows");
        flows.addObject().put("id", "f1").put("name", "Bus-12");
        flows.addObject().put("id", "f2").put("name", "Bus-27");
        header.putArray("outputs");
        ArrayNode variables = header.putArray("variables");
        variables.addObject().put("name", "speed").put("type", "numeric");
        variables.addObject().put("name", "day").put("type", "date");
        return header;
    }

    /**
     * 100 messages, one every 100 ms, odd ones from f1 and even ones from f2; the tenth ones
     * failed on output o2, the 50th dropped. f1 sends its speed (n), a status, whether doors are
     * open, its position and a date; f2 sends x/y points.
     */
    private Path hundredMessages() throws IOException {
        Path file = folder.resolve("buses" + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(file, header(), codec, null)) {
            for (int n = 1; n <= 100; n++) {
                RecordedResult result = RecordedResult.SENT;
                if (n % 10 == 0) {
                    result = RecordedResult.FAILED;
                }
                if (n == 50) {
                    result = RecordedResult.DROPPED;
                }
                Map<String, Object> values = new LinkedHashMap<>();
                String flow = n % 2 == 1 ? "f1" : "f2";
                if ("f1".equals(flow)) {
                    values.put("speed", n);
                    values.put("status", n <= 30 ? "stopped" : "moving");
                    values.put("doorsOpen", n <= 30);
                    values.put("position", Map.of("latitude", "36° N", "longitude", "6° W",
                        "latitudeDecimal", 36.5 + n / 1000.0, "longitudeDecimal", -6.28));
                    values.put("day", "2026-12-06");
                } else {
                    values.put("position", Map.of("x", (double) n, "y", 2.0 * n));
                }
                writer.append(new RecordedMessage(n, 1_000L + 100L * (n - 1), n, "g1", flow,
                    n % 10 == 0 ? "o2" : "o1", result, null, "m" + n, values));
            }
            writer.finish(20_000L);
        }
        return file;
    }

    @Test
    public void countsTheMessagesAndTheirRate() throws IOException {
        service.open(hundredMessages());

        ReplayAnalysis analysis = service.analysis(1, Long.MAX_VALUE, Set.of());

        assertEquals(1, analysis.fromN());
        assertEquals(100, analysis.toN());
        assertEquals(100, analysis.messages());
        assertEquals(90, analysis.sent());
        assertEquals(9, analysis.failed());
        assertEquals(1, analysis.dropped());
        assertEquals(Map.of("o2", 9L), analysis.failedByOutput());
        assertEquals(1_000L, analysis.startMs());
        assertEquals(9_900L, analysis.durationMs());
        assertEquals(100 / 9.9, analysis.averagePerSecond(), DELTA);

        ReplayAnalysis.Rate rate = analysis.rate();
        assertEquals(1_000L, rate.startMs());
        assertEquals(List.of("f1", "f2"), rate.flows().stream().map(ReplayAnalysis.FlowCounts::flowId).toList());
        long total = rate.flows().stream().flatMap(flow -> flow.counts().stream()).mapToLong(Long::longValue).sum();
        assertEquals(100, total);
        assertEquals(9, rate.failed().stream().mapToLong(Long::longValue).sum());
        assertTrue(rate.flows().get(0).counts().size() <= RecordingAnalyzer.TIME_BINS);
        assertTrue(analysis.peakPerSecond() >= analysis.averagePerSecond());
    }

    @Test
    public void countsShortRecordingsPerSecondSoASteadyRateStaysSteady() throws IOException {
        service.open(hundredMessages());

        // 100 messages over 9.9 s: one interval a second, ten messages in each but the last
        ReplayAnalysis.Rate rate = service.analysis(1, Long.MAX_VALUE, Set.of()).rate();
        assertEquals(RecordingAnalyzer.MIN_BIN_MS, rate.binMs());
        List<Long> perSecond = rate.flows().stream()
            .map(ReplayAnalysis.FlowCounts::counts)
            .reduce((a, b) -> java.util.stream.IntStream.range(0, a.size()).mapToObj(i -> a.get(i) + b.get(i)).toList())
            .orElseThrow();
        assertEquals(10, perSecond.size());
        assertEquals(List.of(10L, 10L, 10L, 10L, 10L, 10L, 10L, 10L, 10L, 10L), perSecond);
    }

    @Test
    public void summarisesEachKindOfVariable() throws IOException {
        service.open(hundredMessages());

        ReplayAnalysis analysis = service.analysis(1, Long.MAX_VALUE, Set.of());

        ReplayAnalysis.NumberSeries speed = analysis.numbers().get(0);
        assertEquals(1, analysis.numbers().size());
        assertEquals("speed", speed.name());
        assertEquals("f1", speed.flowId());
        assertEquals(50, speed.count());
        assertEquals(1, speed.min(), DELTA);
        assertEquals(50, speed.avg(), DELTA);
        assertEquals(99, speed.max(), DELTA);
        assertEquals(analysis.rate().flows().get(0).counts().size(), speed.bins().size());
        assertEquals(50, speed.histogram().counts().stream().mapToLong(Long::longValue).sum());
        assertEquals(RecordingAnalyzer.HISTOGRAM_BINS, speed.histogram().counts().size());
        assertFalse(speed.histogram().sampled());

        // The date is left out
        assertEquals(List.of("status", "doorsOpen"),
            analysis.categories().stream().map(ReplayAnalysis.CategorySeries::name).toList());
        ReplayAnalysis.CategorySeries status = analysis.categories().get(0);
        assertEquals(List.of(new ReplayAnalysis.CategoryCount("moving", 35), new ReplayAnalysis.CategoryCount("stopped", 15)),
            status.values());
        assertEquals(0, status.others());
        assertEquals("true", analysis.categories().get(1).values().get(1).value());

        assertEquals(2, analysis.points().size());
        ReplayAnalysis.PointSeries map = analysis.points().get(0);
        assertTrue(map.geographic());
        assertEquals(50, map.count());
        assertArrayEquals(new double[] {36.501, -6.28}, map.points().get(0), DELTA);
        ReplayAnalysis.PointSeries plane = analysis.points().get(1);
        assertFalse(plane.geographic());
        assertArrayEquals(new double[] {2, 4}, plane.points().get(0), DELTA);
    }

    @Test
    public void leavesOutTextsWithTooManyValues() throws IOException {
        Path file = folder.resolve("plates" + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(file, header(), codec, null)) {
            for (int n = 1; n <= RecordingAnalyzer.CATEGORY_LIMIT + 1; n++) {
                writer.append(new RecordedMessage(n, n, n, "g1", "f1", "o1", RecordedResult.SENT, null, "m",
                    Map.of("plate", "plate-" + n, "line", n % 2 == 0 ? "L1" : "L2")));
            }
            writer.finish(100L);
        }
        service.open(file);

        ReplayAnalysis analysis = service.analysis(1, Long.MAX_VALUE, Set.of());

        assertEquals(List.of("line"), analysis.categories().stream().map(ReplayAnalysis.CategorySeries::name).toList());
    }

    @Test
    public void takesOnlyTheRangeAndTheFlowsAsked() throws IOException {
        service.open(hundredMessages());

        ReplayAnalysis analysis = service.analysis(11, 40, Set.of("f1"));

        assertEquals(15, analysis.messages());
        assertEquals(0, analysis.failed());
        assertEquals(List.of("f1"), analysis.rate().flows().stream().map(ReplayAnalysis.FlowCounts::flowId).toList());
        assertEquals(11, analysis.numbers().get(0).min(), DELTA);
        assertEquals(39, analysis.numbers().get(0).max(), DELTA);
        assertEquals(1, analysis.points().size());
    }

    @Test
    public void anEmptySelectionGivesNoSeries() throws IOException {
        service.open(hundredMessages());

        ReplayAnalysis analysis = service.analysis(1, 100, Set.of("missing"));

        assertEquals(0, analysis.messages());
        assertTrue(analysis.numbers().isEmpty());
        assertTrue(analysis.rate().flows().isEmpty());
    }

    @Test
    public void keepsTheLastAnalysisUntilTheRecordingCloses() throws IOException {
        Path file = hundredMessages();
        service.open(file);

        ReplayAnalysis first = service.analysis(1, Long.MAX_VALUE, Set.of());
        assertSame(first, service.analysis(1, 500, Set.of()));
        assertNotSame(first, service.analysis(1, 50, Set.of()));

        service.open(file);
        assertNotSame(first, service.analysis(1, Long.MAX_VALUE, Set.of()));
        service.close();
        assertThrows(IllegalStateException.class, () -> service.analysis(1, 10, Set.of()));
    }
}
