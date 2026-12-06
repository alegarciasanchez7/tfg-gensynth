package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RERUN over the Bridge: a simulation recorded with File Output, then sent again from replay mode
 * (START_REPLAY), writes the same bytes; and the errors of START_REPLAY.
 */
public class ReplayRerunTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ANSWERS = Set.of("CONNECTION_STATUS", "ERROR");

    private UiBridgeWebSocketServer server;
    private WebSocket conn;
    private Path outputDir;
    private Path replayDir;
    private Path recordings;

    @Before
    public void setUp() throws Exception {
        outputDir = Files.createTempDirectory("gensynth-rerun-out-");
        replayDir = Files.createTempDirectory("gensynth-rerun-replay-");
        recordings = Files.createTempDirectory("gensynth-rerun-rec-");
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        conn = mock(WebSocket.class);
        when(conn.isOpen()).thenReturn(true);
    }

    @After
    public void tearDown() {
        server.shutdown();
    }

    private void send(String type, String commandId, String payload) {
        server.handleDesktopCommand("{\"type\":\"" + type + "\",\"commandId\":\"" + commandId
            + "\",\"protocolVersion\":\"1.0.0\",\"payload\":" + payload + "}", conn);
    }

    private List<JsonNode> sent() throws Exception {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(conn, atLeastOnce()).send(captor.capture());
        List<JsonNode> messages = new ArrayList<>();
        for (String message : captor.getAllValues()) {
            messages.add(MAPPER.readTree(message));
        }
        return messages;
    }

    private JsonNode reply(String commandId) throws Exception {
        return sent().stream()
            .filter(m -> commandId.equals(m.path("commandId").asText()))
            .filter(m -> ANSWERS.contains(m.path("type").asText()))
            .findFirst().orElse(null);
    }

    private JsonNode awaitReply(String commandId) throws Exception {
        eventually().until(() -> reply(commandId) != null);
        return reply(commandId);
    }

    private JsonNode lastStatus() throws Exception {
        List<JsonNode> statuses = sent().stream().filter(m -> "REPLAY_STATUS".equals(m.path("type").asText())).toList();
        return statuses.isEmpty() ? null : statuses.get(statuses.size() - 1).path("payload");
    }

    private static String json(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    /** Two groups whose three flows send to one File Output, and a RabbitMQ output not used. */
    private void importPlant() throws Exception {
        String flow = "{\"id\": \"%s\", \"name\": \"%s\", \"technology\": \"file\", \"template\": \"%s\", \"format\": \"json\", \"outputId\": \"o1\"}";
        server.stateCommandHandler.importProject(MAPPER.readTree("""
            {"groups": [
              {"id": "g1", "name": "Planta A", "flows": [%s, %s]},
              {"id": "g2", "name": "Planta B", "flows": [%s]}],
             "outputs": [{"id": "o1", "name": "lecturas", "technology": "file", "connectorConfig": {"outputDir": "%s"}},
                         {"id": "o2", "name": "cola", "technology": "rabbitmq",
                          "connectorConfig": {"host": "localhost", "password": "s3cret"}}],
             "variables": [],
             "settings": {"tick": {"mode": "FIXED_RATE", "value": 10, "unit": "MILLISECONDS"}}}
            """.formatted(flow.formatted("fa", "Temperatura", "{\\\"n\\\":{{n}},\\\"at\\\":\\\"{{n}}-A\\\"}"),
                flow.formatted("fb", "Presion", "{\\\"n\\\":{{n}}}"),
                flow.formatted("fc", "Caudal", "{\\\"n\\\":{{n}}}"),
                json(outputDir))), false);
    }

    private Path recordRun() throws Exception {
        importPlant();
        Path file = recordings.resolve("run.gsrec");
        send("UPDATE_RECORDING", "arm", "{\"enabled\":true,\"path\":\"" + json(file)
            + "\",\"results\":[\"sent\",\"failed\"],\"projectName\":\"planta\"}");
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> server.groupsById.get("g1").flows.get(0).sent.get() >= 10
            && server.groupsById.get("g2").flows.get(0).sent.get() >= 10);
        send("STOP_SYSTEM", "stop", "{}");
        return file;
    }

    private static Path onlyJsonFile(Path folder) throws Exception {
        try (Stream<Path> files = Files.list(folder)) {
            List<Path> json = files.filter(p -> p.toString().endsWith(".json")).toList();
            assertEquals(1, json.size());
            return json.get(0);
        }
    }

    @Test
    public void aRunSentAgainAtMaxWritesTheSameBytes() throws Exception {
        Path file = recordRun();
        byte[] original = Files.readAllBytes(onlyJsonFile(outputDir));

        send("OPEN_RECORDING", "open", "{\"filePath\":\"" + json(file) + "\"}");
        assertEquals("recording_opened", awaitReply("open").path("payload").path("result").asText());
        long messages = awaitReply("open").path("payload").path("recording").path("messages").asLong();

        send("START_REPLAY", "rerun", "{\"speed\":\"max\",\"outputs\":{\"o1\":{\"outputDir\":\"" + json(replayDir) + "\"}}}");
        JsonNode ack = awaitReply("rerun");
        assertEquals(ack.toString(), "replay_started", ack.path("payload").path("result").asText());
        assertEquals("ok", ack.path("payload").path("status").asText());
        assertTrue(ack.path("payload").path("replay").path("outputDir").asText().contains("REPLAY_FILES_"));
        eventually().until(() -> lastStatus() != null && "finished".equals(lastStatus().path("state").asText()));

        assertEquals(messages, lastStatus().path("sent").asLong());
        assertEquals(0, lastStatus().path("failed").asLong());
        assertArrayEquals(original, Files.readAllBytes(onlyJsonFile(replayDir)));
    }

    @Test
    public void twoPassesWriteTheRunTwiceInOneFile() throws Exception {
        Path file = recordRun();
        JsonNode original = MAPPER.readTree(onlyJsonFile(outputDir).toFile());

        send("OPEN_RECORDING", "open", "{\"filePath\":\"" + json(file) + "\"}");
        awaitReply("open");
        send("START_REPLAY", "rerun", "{\"speed\":\"rate\",\"rate\":100000,\"passes\":2,\"fromN\":1,\"toN\":4,"
            + "\"outputs\":{\"o1\":{\"outputDir\":\"" + json(replayDir) + "\"}}}");
        awaitReply("rerun");
        eventually().until(() -> lastStatus() != null && "finished".equals(lastStatus().path("state").asText()));

        JsonNode replayed = MAPPER.readTree(onlyJsonFile(replayDir).toFile());
        assertEquals(8, replayed.size());
        for (int i = 0; i < 8; i++) {
            assertEquals(original.get(i % 4), replayed.get(i));
        }
        assertEquals(2, lastStatus().path("pass").asInt());
    }

    @Test
    public void startReplayErrors() throws Exception {
        send("START_REPLAY", "none", "{\"speed\":\"max\"}");
        assertEquals("NO_RECORDING_OPEN", awaitReply("none").path("payload").path("code").asText());

        Path file = recordRun();
        send("OPEN_RECORDING", "open", "{\"filePath\":\"" + json(file) + "\"}");
        awaitReply("open");

        send("START_REPLAY", "speed", "{\"speed\":\"warp\"}");
        assertEquals("INVALID_PAYLOAD", awaitReply("speed").path("payload").path("code").asText());
        send("START_REPLAY", "rate", "{\"speed\":\"rate\"}");
        assertEquals("INVALID_PAYLOAD", awaitReply("rate").path("payload").path("code").asText());
        send("START_REPLAY", "range", "{\"speed\":\"max\",\"fromN\":5,\"toN\":2}");
        assertEquals("INVALID_PAYLOAD", awaitReply("range").path("payload").path("code").asText());
        send("START_REPLAY", "passes", "{\"speed\":\"max\",\"passes\":\"many\"}");
        assertEquals("INVALID_PAYLOAD", awaitReply("passes").path("payload").path("code").asText());

        // Until stopped, slowly: a second START_REPLAY is refused, STOP_REPLAY ends it
        send("START_REPLAY", "slow", "{\"speed\":\"rate\",\"rate\":1,\"passes\":null,"
            + "\"outputs\":{\"o1\":{\"outputDir\":\"" + json(replayDir) + "\"}}}");
        assertNull(awaitReply("slow").path("payload").path("replay").path("passes").textValue());
        send("START_REPLAY", "again", "{\"speed\":\"max\"}");
        assertEquals("REPLAY_RUNNING", awaitReply("again").path("payload").path("code").asText());
        eventually().until(() -> "running".equals(server.replayEngine.status().state()));
        send("PAUSE_REPLAY", "pause", "{}");
        assertEquals("paused", awaitReply("pause").path("payload").path("replay").path("state").asText());
        send("RESUME_REPLAY", "resume", "{}");
        assertEquals("running", awaitReply("resume").path("payload").path("replay").path("state").asText());
        send("STOP_REPLAY", "stop-replay", "{}");
        assertEquals("stopped", awaitReply("stop-replay").path("payload").path("replay").path("state").asText());

        send("GET_INITIAL_STATE", "init", "{}");
        eventually().until(() -> sent().stream().anyMatch(m -> "INITIAL_STATE".equals(m.path("type").asText())));
        JsonNode initial = sent().stream().filter(m -> "INITIAL_STATE".equals(m.path("type").asText()))
            .reduce((a, b) -> b).orElseThrow().path("payload");
        assertEquals("stopped", initial.path("replayStatus").path("state").asText());
    }

    @Test
    public void closingTheRecordingStopsTheReplay() throws Exception {
        Path file = recordRun();
        send("OPEN_RECORDING", "open", "{\"filePath\":\"" + json(file) + "\"}");
        awaitReply("open");
        send("START_REPLAY", "slow", "{\"speed\":\"rate\",\"rate\":1,\"passes\":null,"
            + "\"outputs\":{\"o1\":{\"outputDir\":\"" + json(replayDir) + "\"}}}");
        awaitReply("slow");

        send("CLOSE_RECORDING", "close", "{}");
        awaitReply("close");

        assertFalse(server.replayEngine.status().isActive());
    }
}
