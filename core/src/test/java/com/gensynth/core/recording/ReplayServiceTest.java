package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.Assert.*;

/**
 * Replay mode: a recording opened, its feed read page by page with filters, and its timeline.
 */
public class ReplayServiceTest {

    private final RecordingCodec codec = new RecordingCodec();
    private Path folder;
    private Path cacheDir;
    private ReplayService service;

    @Before
    public void setUp() throws IOException {
        folder = Files.createTempDirectory("gensynth-replay-");
        cacheDir = folder.resolve("cache");
        service = new ReplayService(cacheDir, codec);
    }

    private ObjectNode header() {
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.putArray("results").add("sent").add("failed");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Stations");
        ArrayNode flows = header.putArray("flows");
        flows.addObject().put("id", "f1").put("name", "North");
        flows.addObject().put("id", "f2").put("name", "South");
        header.putArray("outputs");
        header.putArray("variables");
        return header;
    }

    /**
     * Ten messages, one second apart (the fifth and the sixth at the same time): even ones from
     * f2, every third one failed, the text names its order.
     */
    private Path tenMessages(String name) throws IOException {
        Path file = folder.resolve(name + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(file, header(), codec, null)) {
            for (int n = 1; n <= 10; n++) {
                RecordedResult result = n % 3 == 0 ? RecordedResult.FAILED : RecordedResult.SENT;
                long time = 10_000L + 1_000L * (n == 6 ? 5 : n);
                writer.append(new RecordedMessage(n, time, n, "g1", n % 2 == 0 ? "f2" : "f1", "o1", result,
                    null, "reading " + n, Map.of("n", n)));
            }
            writer.finish(30_000L);
        }
        return file;
    }

    private static List<Long> orders(ReplayPage page) {
        return page.rows().stream().map(row -> row.message().n()).toList();
    }

    private List<Path> cacheFiles() throws IOException {
        if (!Files.isDirectory(cacheDir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(cacheDir)) {
            return files.toList();
        }
    }

    @Test
    public void readsPagesInOrderWithTheTimeSinceThePreviousMessage() throws Exception {
        service.open(tenMessages("run"));

        ReplayPage first = service.page(new ReplayQuery(0, 4, null, null, null));
        assertEquals(10, first.matched());
        assertEquals(List.of(1L, 2L, 3L, 4L), orders(first));
        assertEquals(0, first.rows().get(0).sincePrevious());
        assertEquals(1_000, first.rows().get(1).sincePrevious());

        ReplayPage last = service.page(new ReplayQuery(8, 500, null, null, null));
        assertEquals(List.of(9L, 10L), orders(last));
        ReplayPage sixth = service.page(new ReplayQuery(5, 1, null, null, null));
        assertEquals("Same time as the message before it", 0, sixth.rows().get(0).sincePrevious());

        assertTrue(service.page(new ReplayQuery(10, 5, null, null, null)).rows().isEmpty());
    }

    @Test
    public void filtersByFlowResultAndText() throws Exception {
        service.open(tenMessages("run"));

        ReplayPage evenFlow = service.page(new ReplayQuery(0, 500, Set.of("f2"), null, null));
        assertEquals(List.of(2L, 4L, 6L, 8L, 10L), orders(evenFlow));
        assertEquals(5, evenFlow.matched());

        ReplayPage failed = service.page(new ReplayQuery(1, 500, null, Set.of(RecordedResult.FAILED), null));
        assertEquals("Rows of the filtered list, from the second one", List.of(6L, 9L), orders(failed));
        assertEquals(3, failed.matched());

        ReplayPage text = service.page(new ReplayQuery(0, 500, Set.of("f1"), null, "READING 1"));
        assertEquals("Case-insensitive search in the text", List.of(1L), orders(text));

        ReplayPage both = service.page(new ReplayQuery(0, 500, Set.of("f2"), Set.of(RecordedResult.FAILED), null));
        assertEquals(List.of(6L), orders(both));
    }

    @Test
    public void countsTheMessagesOfEachFlowAndResultAndTheTimeline() throws Exception {
        RecordingIndex index = service.open(tenMessages("run"));

        assertEquals(7, index.count(RecordedResult.SENT));
        assertEquals(3, index.count(RecordedResult.FAILED));
        assertEquals(0, index.count(RecordedResult.DROPPED));
        assertEquals(Map.of("f1", 5, "f2", 5), index.flowCounts());

        RecordingTimeline timeline = index.timeline(5);
        assertEquals(11_000L, timeline.startMs());
        assertEquals(5, timeline.total().size());
        assertEquals(10, timeline.total().stream().mapToInt(Integer::intValue).sum());
        assertEquals(3, timeline.failed().stream().mapToInt(Integer::intValue).sum());
        assertTrue(timeline.binMs() * timeline.total().size() >= 9_001L);

        RecordingTimeline fine = index.timeline(500);
        assertTrue("Never more intervals than milliseconds", fine.total().size() <= 500);
    }

    @Test
    public void openingAnotherRecordingClosesTheFirstAndClosingDeletesTheCache() throws Exception {
        Path first = tenMessages("first");
        Path second = tenMessages("second");
        service.open(first);
        assertEquals(1, cacheFiles().size());

        RecordingIndex opened = service.open(second);
        assertEquals(second, opened.file());
        assertEquals(1, cacheFiles().size());
        assertSame(opened, service.current().orElseThrow());

        service.close();
        assertFalse(service.isOpen());
        assertTrue(cacheFiles().isEmpty());
        service.close();
    }

    @Test
    public void openingDeletesTheCachesLeftByAnAbruptClose() throws Exception {
        Files.createDirectories(cacheDir);
        Path leftover = Files.writeString(cacheDir.resolve("replay-123.jsonl"), "{}\n");
        Path other = Files.writeString(cacheDir.resolve("keep.txt"), "not a cache");

        service.open(tenMessages("run"));

        assertFalse(Files.exists(leftover));
        assertTrue(Files.exists(other));
    }

    @Test
    public void aFileThatIsNotARecordingLeavesNothingOpen() throws Exception {
        Path notGzip = Files.writeString(folder.resolve("fake" + RecordingFormat.EXTENSION), "hello");

        assertThrows(IllegalArgumentException.class, () -> service.open(notGzip));

        assertFalse(service.isOpen());
        assertThrows(IllegalStateException.class, () -> service.page(new ReplayQuery(0, 10, null, null, null)));
    }

    @Test
    public void theQueryKeepsItsLimitsAndIgnoresABlankText() {
        ReplayQuery query = new ReplayQuery(-3, 100_000, null, null, "  ");
        assertEquals(0, query.offset());
        assertEquals(ReplayQuery.MAX_LIMIT, query.limit());
        assertNull(query.text());
        assertTrue(query.unfiltered());
        assertEquals(1, new ReplayQuery(0, 0, Set.of(), Set.of(), null).limit());
        assertFalse(new ReplayQuery(0, 1, new java.util.HashSet<>(new ArrayList<>(List.of("f1"))), null, null).unfiltered());
    }
}
