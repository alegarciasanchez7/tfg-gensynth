package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.*;

/**
 * Writing and reading {@code .gsrec} files: the format, the writer and the index.
 */
public class RecordingFilesTest {

    private final RecordingCodec codec = new RecordingCodec();

    private static Path tempDir() throws IOException {
        return Files.createTempDirectory("gensynth-rec-");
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
        ObjectNode output = header.putArray("outputs").addObject();
        output.put("id", "o1").put("name", "weather").put("technology", "rabbitmq");
        output.putObject("connectorConfig").put("host", "localhost").putNull("password");
        output.putArray("secretFields").add("password");
        header.putArray("variables");
        return header;
    }

    private static RecordedMessage message(long n, String flow, RecordedResult result, String text) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("temperature", 18.5 + n);
        values.put("status", n % 2 == 0 ? "OK" : "WARN");
        values.put("point", Map.of("latitude", 36.5, "longitude", -6.29));
        return new RecordedMessage(n, 1_000L * n, n, "g1", flow, "o1", result,
            result == RecordedResult.FAILED ? "Publish failed: down" : null, text, values);
    }

    private Path write(Path folder, List<RecordedMessage> messages) throws IOException {
        Path file = folder.resolve("run" + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(file, header(), codec, null)) {
            messages.forEach(writer::append);
            RecordingSummary summary = writer.finish(99_000L);
            assertEquals(messages.size(), summary.messages());
        }
        return file;
    }

    @Test
    public void writesAndReadsEveryFieldInOrder() throws Exception {
        Path folder = tempDir();
        List<RecordedMessage> messages = List.of(
            message(1, "f1", RecordedResult.SENT, "{\"t\":19.5}"),
            message(2, "f2", RecordedResult.FAILED, "line one\nline two"),
            message(3, "f1", RecordedResult.DROPPED, null));
        Path file = write(folder, messages);

        try (RecordingIndex index = RecordingIndex.open(file, folder.resolve("cache"), codec)) {
            assertEquals(3, index.size());
            assertEquals("weather", index.header().path("outputs").get(0).path("name").asText());
            assertEquals(3, index.footer().path("messages").asLong());
            assertEquals(1, index.footer().path("failed").asLong());
            for (int i = 0; i < messages.size(); i++) {
                RecordedMessage read = index.message(i);
                RecordedMessage written = messages.get(i);
                assertEquals(written.n(), read.n());
                assertEquals(written.time(), read.time());
                assertEquals(written.flowId(), read.flowId());
                assertEquals(written.outputId(), read.outputId());
                assertEquals(written.result(), read.result());
                assertEquals(written.error(), read.error());
                assertEquals(written.text(), read.text());
                assertEquals(written.values().get("status"), read.values().get("status"));
                assertEquals(((Number) written.values().get("temperature")).doubleValue(),
                    ((Number) read.values().get("temperature")).doubleValue(), 1e-9);
                assertEquals(36.5, ((Map<?, ?>) read.values().get("point")).get("latitude"));
            }
            assertEquals(List.of("f1", "f2"), index.flowIds());
            assertEquals(RecordedResult.DROPPED, index.result(2));
        }
    }

    @Test
    public void filtersPagesByFlowResultAndText() throws Exception {
        Path folder = tempDir();
        List<RecordedMessage> messages = new ArrayList<>();
        for (int n = 1; n <= 50; n++) {
            messages.add(message(n, n % 2 == 0 ? "f2" : "f1", n % 10 == 0 ? RecordedResult.FAILED : RecordedResult.SENT,
                "{\"n\":" + n + ",\"tag\":\"" + (n == 33 ? "Needle" : "hay") + "\"}"));
        }
        Path file = write(folder, messages);

        try (RecordingIndex index = RecordingIndex.open(file, folder.resolve("cache"), codec)) {
            List<RecordedMessage> page = index.page(11, 5, Set.of("f2"), Set.of(RecordedResult.SENT), null);
            assertEquals(List.of(12L, 14L, 16L, 18L, 22L), page.stream().map(RecordedMessage::n).toList());
            assertEquals(List.of(33L), index.page(1, 10, null, null, "needle").stream().map(RecordedMessage::n).toList());
            assertEquals(5, index.count(1, 50, null, Set.of(RecordedResult.FAILED)));
            assertEquals(3, index.count(1, 30, Set.of("f2"), Set.of(RecordedResult.FAILED)));
        }
    }

    @Test
    public void opensAFileClosedAbruptlyUpToItsLastFlush() throws Exception {
        Path folder = tempDir();
        Path file = folder.resolve("crash" + RecordingFormat.EXTENSION);
        // Same shape as the writer: a sync-flushed gzip stream that is never finished
        OutputStream raw = Files.newOutputStream(file);
        GZIPOutputStream gzip = new GZIPOutputStream(raw, true);
        gzip.write(codec.encode(header()));
        gzip.write('\n');
        gzip.write(codec.encode(message(1, "f1", RecordedResult.SENT, "a")));
        gzip.write('\n');
        gzip.write("{\"n\":2,\"t\":2000,\"r\":\"S\",\"m\":\"unfini".getBytes(StandardCharsets.UTF_8));
        gzip.flush();
        raw.close();

        try (RecordingIndex index = RecordingIndex.open(file, folder.resolve("cache"), codec)) {
            assertEquals(1, index.size());
            assertNull(index.footer());
            assertEquals("a", index.message(0).text());
        }
    }

    @Test
    public void rejectsFilesThatAreNotRecordings() throws Exception {
        Path folder = tempDir();
        Path plain = Files.writeString(folder.resolve("plain" + RecordingFormat.EXTENSION), "not gzip");
        IllegalArgumentException notGzip = assertThrows(IllegalArgumentException.class,
            () -> RecordingIndex.open(plain, folder.resolve("cache"), codec));
        assertTrue(notGzip.getMessage().contains("Not a GenSynth recording"));

        Path project = folder.resolve("project" + RecordingFormat.EXTENSION);
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(project))) {
            out.write("{\"format\":\"gensynth-project\",\"version\":\"1.0.0\"}\n".getBytes(StandardCharsets.UTF_8));
        }
        assertThrows(IllegalArgumentException.class, () -> RecordingIndex.open(project, folder.resolve("cache"), codec));

        Path wrongExtension = Files.copy(project, folder.resolve("project.gsynth"));
        assertThrows(IllegalArgumentException.class, () -> RecordingIndex.open(wrongExtension, folder.resolve("cache"), codec));
    }

    @Test
    public void closingDeletesTheCacheFile() throws Exception {
        Path folder = tempDir();
        Path file = write(folder, List.of(message(1, "f1", RecordedResult.SENT, "x")));
        Path cache = folder.resolve("cache");
        RecordingIndex index = RecordingIndex.open(file, cache, codec);
        try (var files = Files.list(cache)) {
            assertEquals(1, files.count());
        }
        index.close();
        try (var files = Files.list(cache)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    public void aWriteErrorStopsTheRecordingAndTellsTheListener() throws Exception {
        Path folder = tempDir();
        Path file = folder.resolve("full" + RecordingFormat.EXTENSION);
        AtomicReference<IOException> told = new AtomicReference<>();
        RecordingWriter writer = RecordingWriter.create(file, header(), codec, told::set);
        // Make the next write fail by appending a message that Jackson cannot encode
        Map<String, Object> bad = Map.of("self", new Object());
        writer.append(new RecordedMessage(1, 1, 1, "g1", "f1", "o1", RecordedResult.SENT, null, "x", bad));
        assertThrows(IOException.class, () -> writer.finish(2));
        assertNotNull(told.get());
        assertNotNull(writer.failure());
    }

    @Test
    public void proposesDatedNamesAndAvoidsExistingFiles() throws Exception {
        assertEquals("weather demo_2026-12-06_18-30-12.gsrec",
            RecordingFormat.defaultFileName(" weather demo ", LocalDateTime.of(2026, 12, 6, 18, 30, 12)));
        assertEquals("a_b_2026-12-06_18-30-12.gsrec",
            RecordingFormat.defaultFileName("a/b", LocalDateTime.of(2026, 12, 6, 18, 30, 12)));
        assertTrue(RecordingFormat.defaultFileName(null, LocalDateTime.now()).startsWith("simulation_"));
        assertEquals("x.gsrec", RecordingFormat.ensureExtension("x"));
        assertEquals("x.GSREC", RecordingFormat.ensureExtension("x.GSREC"));

        Path folder = tempDir();
        Path wanted = folder.resolve("run.gsrec");
        assertEquals(wanted, RecordingFormat.firstFreeFile(wanted));
        Files.createFile(wanted);
        assertEquals(folder.resolve("run_2.gsrec"), RecordingFormat.firstFreeFile(wanted));
        Files.createFile(folder.resolve("run_2.gsrec"));
        assertEquals(folder.resolve("run_3.gsrec"), RecordingFormat.firstFreeFile(wanted));
    }

    @Test
    public void resultCodesRoundTrip() {
        for (RecordedResult result : RecordedResult.values()) {
            assertEquals(result, RecordedResult.fromCode(result.code()));
            assertEquals(result, RecordedResult.fromWire(result.wireValue().toUpperCase()));
        }
        assertThrows(IllegalArgumentException.class, () -> RecordedResult.fromWire("lost"));
        assertEquals(Arrays.asList("sent", "failed", "dropped"),
            Arrays.stream(RecordedResult.values()).map(RecordedResult::wireValue).toList());
    }
}
