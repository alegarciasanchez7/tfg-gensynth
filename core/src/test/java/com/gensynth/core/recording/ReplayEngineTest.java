package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.api.IReplayEngine;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;

/**
 * RERUN: the messages of a recording sent again, byte for byte, in order, at the pace asked for.
 */
public class ReplayEngineTest {

    private static final long MS = TimeUnit.MILLISECONDS.toNanos(1);

    /** A clock that only moves when the replay waits. */
    private static final class FakeClock implements ReplayClock {
        private final AtomicLong now = new AtomicLong(1_000_000_000L);

        @Override
        public long nanoTime() {
            return now.get();
        }

        @Override
        public void sleepNanos(long nanos) {
            now.addAndGet(nanos);
        }
    }

    /** What an output received: the bytes and when. */
    private record Received(String outputId, String text, long at) {
    }

    /** An opened output, with the settings and context it was opened with. */
    private record Opened(String technology, Map<String, Object> config, ConnectorContext context) {
    }

    private final RecordingCodec codec = new RecordingCodec();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final List<Opened> opened = new CopyOnWriteArrayList<>();
    private final List<ReplayStatus> changes = new CopyOnWriteArrayList<>();
    private final List<String> closed = new CopyOnWriteArrayList<>();
    private Path folder;
    private RecordingIndex index;
    private ReplayEngine engine;
    private ReplayClock clock;
    /** Text of the messages the outputs refuse. */
    private Set<String> refused = Set.of();

    @Before
    public void setUp() throws IOException {
        folder = Files.createTempDirectory("gensynth-rerun-");
    }

    @After
    public void tearDown() throws IOException {
        if (engine != null) {
            engine.stop();
        }
        if (index != null) {
            index.close();
        }
    }

    private void useClock(ReplayClock replayClock) {
        clock = replayClock;
        engine = new ReplayEngine(this::open, clock, changes::add);
    }

    private ConnectorSession open(String technology, Map<String, Object> config, ConnectorContext context) {
        opened.add(new Opened(technology, config, context));
        String outputId = context.flowName();
        return new ConnectorSession() {
            @Override
            public void send(byte[] payload, Map<String, String> headers) {
                String text = new String(payload, StandardCharsets.UTF_8);
                if (refused.contains(text)) {
                    throw new IllegalStateException("refused " + text);
                }
                received.add(new Received(outputId, text, clock.nanoTime()));
            }

            @Override
            public void close() {
                closed.add(outputId);
            }
        };
    }

    /**
     * Six messages: f1 to the file output "Out A", f2 to the broker "Out B" whose password was not
     * saved. Times (ms): 0, 100, 100, 400, 1000, 1000 after the first. The third one failed.
     */
    private void openRecording() throws IOException {
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.putArray("results").add("sent").add("failed");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Plant");
        ArrayNode flows = header.putArray("flows");
        flows.addObject().put("id", "f1").put("name", "Temperature").put("outputId", "o1").put("fileFormat", "csv");
        flows.addObject().put("id", "f2").put("name", "Pressure").put("outputId", "o2");
        ArrayNode outputs = header.putArray("outputs");
        ObjectNode file = outputs.addObject().put("id", "o1").put("name", "Out A").put("technology", "file");
        file.putObject("connectorConfig").put("folder", "out");
        file.putArray("secretFields");
        ObjectNode broker = outputs.addObject().put("id", "o2").put("name", "Out B").put("technology", "rabbitmq");
        broker.putObject("connectorConfig").put("host", "localhost").putNull("password");
        broker.putArray("secretFields").add("password");
        header.putArray("variables");

        long[] offsets = {0, 100, 100, 400, 1000, 1000};
        Path recording = folder.resolve("plant" + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(recording, header, codec, null)) {
            for (int n = 1; n <= offsets.length; n++) {
                boolean first = n % 2 == 1;
                writer.append(new RecordedMessage(n, 50_000L + offsets[n - 1], n, "g1", first ? "f1" : "f2",
                    first ? "o1" : "o2", n == 3 ? RecordedResult.FAILED : RecordedResult.SENT, null,
                    "{\"n\":" + n + ",\"at\":\"2026-12-06T10:00:00Z\"}", Map.of("n", n)));
            }
            writer.finish(60_000L);
        }
        index = RecordingIndex.open(recording, folder.resolve("cache"), codec);
    }

    private static ReplayRequest all(ReplaySpeed speed, Integer passes) {
        return new ReplayRequest(1, Long.MAX_VALUE, null, null, speed, passes,
            Map.of("o2", Map.of("password", "secret")));
    }

    private ReplayStatus awaitEnd() {
        eventually().until(() -> !engine.status().isActive());
        return engine.status();
    }

    private List<String> texts() {
        return received.stream().map(Received::text).toList();
    }

    private List<Long> sendTimesMs() {
        long start = received.get(0).at();
        return received.stream().map(r -> (r.at() - start) / MS).toList();
    }

    @Test
    public void maxSendsEveryMessageOnceInOrderWithTheExactText() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, all(ReplaySpeed.max(), 1), "replay-out");
        ReplayStatus end = awaitEnd();

        List<String> expected = new ArrayList<>();
        for (int n = 1; n <= 6; n++) {
            expected.add("{\"n\":" + n + ",\"at\":\"2026-12-06T10:00:00Z\"}");
        }
        assertEquals(expected, texts());
        assertEquals(List.of(0L, 0L, 0L, 0L, 0L, 0L), sendTimesMs());
        assertEquals("finished", end.state());
        assertEquals(6, end.sent());
        assertEquals(0, end.failed());
        assertEquals(6, end.currentN());
        assertEquals(1, end.pass());
        assertEquals("replay-out", end.outputDir());
        assertEquals(List.of("starting", "running", "running", "finished"),
            changes.stream().map(ReplayStatus::state).toList());
    }

    @Test
    public void resetForgetsAnEndedReplay() throws Exception {
        openRecording();
        useClock(new FakeClock());
        engine.start(index, all(ReplaySpeed.max(), 1), "replay-out");
        awaitEnd();
        changes.clear();

        engine.reset();
        ReplayStatus idle = engine.status();
        assertEquals("idle", idle.state());
        assertEquals(0, idle.sent());
        assertNull(idle.outputDir());
        assertEquals(List.of("idle"), changes.stream().map(ReplayStatus::state).toList());

        // Already idle: nothing to tell
        engine.reset();
        assertEquals(1, changes.size());
    }

    @Test
    public void theOriginalPaceKeepsTheGapsDividedByTheFactor() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, all(ReplaySpeed.pace(1.0), 1), "out");
        awaitEnd();
        assertEquals(List.of(0L, 100L, 100L, 400L, 1000L, 1000L), sendTimesMs());

        received.clear();
        engine.start(index, all(ReplaySpeed.pace(4.0), 1), "out");
        awaitEnd();
        assertEquals(List.of(0L, 25L, 25L, 100L, 250L, 250L), sendTimesMs());
    }

    @Test
    public void aFixedRateSpacesTheMessagesEvenly() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, all(ReplaySpeed.fixedRate(10), 1), "out");
        awaitEnd();

        assertEquals(List.of(0L, 100L, 200L, 300L, 400L, 500L), sendTimesMs());
    }

    @Test
    public void theRangeFlowsAndResultsChooseWhatIsSent() throws Exception {
        openRecording();
        useClock(new FakeClock());

        // Messages 2 to 5 of f1, only those that were sent: 5 (3 failed)
        engine.start(index, new ReplayRequest(2, 5, Set.of("f1"), Set.of(RecordedResult.SENT),
            ReplaySpeed.max(), 1, null), "out");
        ReplayStatus end = awaitEnd();

        assertEquals(List.of("{\"n\":5,\"at\":\"2026-12-06T10:00:00Z\"}"), texts());
        assertEquals(1, end.perPass());
        assertEquals(2, end.fromN());
        assertEquals(5, end.toN());
        // Only the output of f1 is opened: no password is needed for f2's
        assertEquals(List.of("Out A"), opened.stream().map(o -> o.context().flowName()).toList());
    }

    @Test
    public void theRangeEndsAtTheLastMessage() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, new ReplayRequest(5, 99, null, null, ReplaySpeed.max(), 1,
            Map.of("o2", Map.of("password", "secret"))), "out");
        ReplayStatus end = awaitEnd();

        assertEquals(6, end.toN());
        assertEquals(2, end.sent());
    }

    @Test
    public void passesRepeatTheRangeThroughTheSameOutputs() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, all(ReplaySpeed.pace(1.0), 3), "out");
        ReplayStatus end = awaitEnd();

        assertEquals(18, end.sent());
        assertEquals(3, end.pass());
        // Every pass starts at the pace of the first: the gaps repeat
        List<Long> times = sendTimesMs();
        assertEquals(List.of(0L, 100L, 100L, 400L, 1000L, 1000L), times.subList(0, 6));
        assertEquals(times.get(7) - times.get(6), 100L);
        // Each output opened once and closed once, for all the passes
        assertEquals(2, opened.size());
        assertEquals(2, closed.size());
    }

    @Test
    public void untilStoppedRepeatsUntilStop() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, all(ReplaySpeed.max(), null), "out");
        eventually().until(() -> engine.status().sent() > 30);
        engine.stop();

        ReplayStatus end = engine.status();
        assertEquals("stopped", end.state());
        assertNull(end.passes());
        assertTrue(end.pass() > 5);
        assertEquals(2, closed.size());
    }

    @Test
    public void outputsOpenWithTheRecordedSettingsTheChangesAndTheFileFormat() throws Exception {
        openRecording();
        useClock(new FakeClock());

        engine.start(index, new ReplayRequest(1, 6, null, null, ReplaySpeed.max(), 1,
            Map.of("o2", Map.of("password", "secret", "host", "broker.local"))), "replay-dir");
        awaitEnd();

        Opened file = opened.stream().filter(o -> o.technology().equals("file")).findFirst().orElseThrow();
        assertEquals(Map.of("folder", "out", "format", "csv"), file.config());
        assertEquals(new ConnectorContext("Out A", ReplayEngine.REPLAY_GROUP, "replay-dir"), file.context());
        Opened broker = opened.stream().filter(o -> o.technology().equals("rabbitmq")).findFirst().orElseThrow();
        assertEquals("secret", broker.config().get("password"));
        assertEquals("broker.local", broker.config().get("host"));
    }

    @Test
    public void aPasswordNotSavedMustBeGiven() throws Exception {
        openRecording();
        useClock(new FakeClock());

        ReplayRequest noPassword = new ReplayRequest(1, 6, null, null, ReplaySpeed.max(), 1, null);
        IReplayEngine.MissingPasswordException missing = assertThrows(IReplayEngine.MissingPasswordException.class,
            () -> engine.start(index, noPassword, "out"));
        assertEquals("o2", missing.outputId());
        assertTrue(missing.getMessage().contains("Out B"));
        assertEquals("idle", engine.status().state());
        assertTrue(opened.isEmpty());
    }

    @Test
    public void nothingToSendIsRefused() throws Exception {
        openRecording();
        useClock(new FakeClock());

        ReplayRequest none = new ReplayRequest(1, 6, Set.of("missing"), null, ReplaySpeed.max(), 1, null);
        assertThrows(IllegalArgumentException.class, () -> engine.start(index, none, "out"));
    }

    @Test
    public void aMessageRefusedCountsAsFailedAndTheReplayGoesOn() throws Exception {
        openRecording();
        useClock(new FakeClock());
        refused = Set.of("{\"n\":2,\"at\":\"2026-12-06T10:00:00Z\"}");

        engine.start(index, all(ReplaySpeed.max(), 1), "out");
        ReplayStatus end = awaitEnd();

        assertEquals("finished", end.state());
        assertEquals(5, end.sent());
        assertEquals(1, end.failed());
        assertTrue(end.error().contains("refused"));
    }

    @Test
    public void anOutputThatCannotOpenEndsTheReplayWithAnError() throws Exception {
        openRecording();
        clock = new FakeClock();
        engine = new ReplayEngine((technology, config, context) -> {
            throw new IOException("connection refused");
        }, clock, changes::add);

        engine.start(index, all(ReplaySpeed.max(), 1), "out");
        ReplayStatus end = awaitEnd();

        assertEquals("error", end.state());
        assertTrue(end.error(), end.error().contains("connection refused"));
        assertEquals(0, end.sent());
    }

    @Test
    public void aSecondReplayIsRefusedWhileOneRuns() throws Exception {
        openRecording();
        useClock(ReplayClock.SYSTEM);

        engine.start(index, all(ReplaySpeed.fixedRate(5), null), "out");
        assertThrows(IllegalStateException.class, () -> engine.start(index, all(ReplaySpeed.max(), 1), "out"));
    }

    @Test
    public void pauseHoldsTheReplayAndResumeGoesOnFromTheSameMessage() throws Exception {
        openRecording();
        useClock(ReplayClock.SYSTEM);

        engine.start(index, all(ReplaySpeed.fixedRate(20), 1), "out");
        eventually().until(() -> received.size() >= 2);
        engine.pause();
        assertEquals("paused", engine.status().state());
        long held = engine.status().sent();
        Thread.sleep(300);
        // At most the message being sent when the pause came
        assertTrue(engine.status().sent() <= held + 1);
        long afterPause = engine.status().sent();
        Thread.sleep(200);
        assertEquals(afterPause, engine.status().sent());

        engine.resume();
        ReplayStatus end = awaitEnd();
        assertEquals("finished", end.state());
        assertEquals(6, end.sent());
        List<String> sorted = new ArrayList<>(texts());
        Collections.sort(sorted);
        assertEquals(sorted, texts());
    }

    @Test
    public void stopEndsAPausedReplay() throws Exception {
        openRecording();
        useClock(ReplayClock.SYSTEM);

        engine.start(index, all(ReplaySpeed.fixedRate(10), 1), "out");
        eventually().until(() -> received.size() >= 1);
        engine.pause();
        engine.stop();

        assertEquals("stopped", engine.status().state());
        assertTrue(engine.status().sent() < 6);
        assertEquals(2, closed.size());
    }

    @Test
    public void speedsAndRequestsAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> new ReplaySpeed(1.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> ReplaySpeed.pace(0.0));
        assertThrows(IllegalArgumentException.class, () -> ReplaySpeed.fixedRate(-1));
        assertTrue(ReplaySpeed.max().isMax());
        assertThrows(IllegalArgumentException.class,
            () -> new ReplayRequest(0, 5, null, null, ReplaySpeed.max(), 1, null));
        assertThrows(IllegalArgumentException.class,
            () -> new ReplayRequest(5, 4, null, null, ReplaySpeed.max(), 1, null));
        assertThrows(IllegalArgumentException.class,
            () -> new ReplayRequest(1, 4, null, null, ReplaySpeed.max(), 0, null));
    }
}
