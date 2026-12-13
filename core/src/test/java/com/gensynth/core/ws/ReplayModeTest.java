package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.recording.RecordedMessage;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.recording.RecordingWriter;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Replay mode over the Bridge: OPEN_RECORDING, the feed (GET_REPLAY_MESSAGES), START refused
 * while a recording is open, and CLOSE_RECORDING.
 */
public class ReplayModeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Messages that answer a command: its ack, its error or the initial state. */
    private static final java.util.Set<String> ANSWERS = java.util.Set.of("CONNECTION_STATUS", "ERROR", "INITIAL_STATE");

    private UiBridgeWebSocketServer server;
    private WebSocket conn;
    private Path folder;

    @Before
    public void setUp() throws Exception {
        folder = Files.createTempDirectory("gensynth-replay-mode-");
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

    private List<JsonNode> broadcasts(String type) throws Exception {
        return sent().stream().filter(m -> type.equals(m.path("type").asText())).toList();
    }

    private static String json(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    /** Three messages of two flows; the second one failed. Passwords are already null in the header. */
    private Path recording() throws Exception {
        RecordingCodec codec = new RecordingCodec();
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.put("project", "plant");
        header.putArray("results").add("sent").add("failed");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Plant");
        header.putArray("flows").addObject().put("id", "f1").put("name", "Temperature").put("groupId", "g1").put("outputId", "o1");
        ((com.fasterxml.jackson.databind.node.ArrayNode) header.get("flows"))
            .addObject().put("id", "f2").put("name", "Pressure").put("groupId", "g1").put("outputId", "o1");
        ObjectNode output = header.putArray("outputs").addObject();
        output.put("id", "o1").put("name", "broker").put("technology", "rabbitmq");
        output.putObject("connectorConfig").put("host", "localhost").putNull("password");
        output.putArray("secretFields").add("password");
        header.putArray("variables");
        Path file = folder.resolve("plant" + RecordingFormat.EXTENSION);
        try (RecordingWriter writer = RecordingWriter.create(file, header, codec, null)) {
            writer.append(new RecordedMessage(1, 5_000, 1, "g1", "f1", "o1", RecordedResult.SENT, null, "{\"t\":20}", Map.of("t", 20)));
            writer.append(new RecordedMessage(2, 5_250, 1, "g1", "f2", "o1", RecordedResult.FAILED, "broker down", "{\"p\":1}", Map.of("p", 1)));
            writer.append(new RecordedMessage(3, 6_000, 2, "g1", "f1", "o1", RecordedResult.SENT, null, "{\"t\":21}", Map.of("t", 21)));
            writer.finish(7_000);
        }
        return file;
    }

    private JsonNode open(Path file) throws Exception {
        send("OPEN_RECORDING", "open-1", "{\"filePath\":\"" + json(file) + "\"}");
        return awaitReply("open-1");
    }

    @Test
    public void opensARecordingWithItsTotalsFlowsAndTimeline() throws Exception {
        Path file = recording();

        JsonNode ack = open(file);

        assertEquals("recording_opened", ack.path("payload").path("result").asText());
        JsonNode recording = ack.path("payload").path("recording");
        assertEquals(file.toAbsolutePath().toString(), recording.path("path").asText());
        assertEquals("plant.gsrec", recording.path("fileName").asText());
        assertTrue(recording.path("complete").asBoolean());
        assertEquals(3, recording.path("messages").asInt());
        assertEquals(2, recording.path("sent").asInt());
        assertEquals(1, recording.path("failed").asInt());
        assertEquals(5_000, recording.path("firstTime").asLong());
        assertEquals(1_000, recording.path("durationMs").asLong());
        assertEquals("Temperature", recording.path("flows").get(0).path("name").asText());
        assertEquals(2, recording.path("flows").get(0).path("messages").asInt());
        assertEquals(1, recording.path("flows").get(1).path("messages").asInt());
        assertTrue(recording.path("header").path("outputs").get(0).path("connectorConfig").path("password").isNull());
        assertEquals(3, sum(recording.path("timeline").path("total")));
        assertEquals(1, sum(recording.path("timeline").path("failed")));

        assertEquals(1, broadcasts("RECORDING_OPENED").size());
        send("GET_INITIAL_STATE", "init-1", "{}");
        assertEquals(3, reply("init-1").path("payload").path("replay").path("messages").asInt());
    }

    private static int sum(JsonNode numbers) {
        int sum = 0;
        for (JsonNode number : numbers) {
            sum += number.asInt();
        }
        return sum;
    }

    @Test
    public void readsTheFeedWithFilters() throws Exception {
        open(recording());

        send("GET_REPLAY_MESSAGES", "page-1", "{\"offset\":0,\"limit\":2}");
        JsonNode page = reply("page-1").path("payload");
        assertEquals(3, page.path("matched").asInt());
        assertEquals(2, page.path("messages").size());
        JsonNode second = page.path("messages").get(1);
        assertEquals(2, second.path("n").asInt());
        assertEquals(250, second.path("dt").asLong());
        assertEquals("failed", second.path("result").asText());
        assertEquals("broker down", second.path("error").asText());
        assertEquals("{\"p\":1}", second.path("text").asText());
        assertEquals(1, second.path("values").path("p").asInt());

        send("GET_REPLAY_MESSAGES", "page-2", "{\"offset\":0,\"limit\":10,\"flows\":[\"f1\"],\"results\":[\"sent\"],\"text\":\"21\"}");
        JsonNode filtered = reply("page-2").path("payload");
        assertEquals(1, filtered.path("matched").asInt());
        assertEquals(3, filtered.path("messages").get(0).path("n").asInt());

        send("GET_REPLAY_MESSAGES", "page-3", "{\"results\":[\"lost\"]}");
        assertEquals("INVALID_PAYLOAD", reply("page-3").path("payload").path("code").asText());
    }

    @Test
    public void analysesARangeOfTheRecording() throws Exception {
        send("GET_REPLAY_ANALYSIS", "analysis-0", "{}");
        assertEquals("NO_RECORDING_OPEN", reply("analysis-0").path("payload").path("code").asText());
        open(recording());

        send("GET_REPLAY_ANALYSIS", "analysis-1", "{}");
        JsonNode reply = awaitReply("analysis-1").path("payload");
        assertEquals("replay_analysis", reply.path("result").asText());
        JsonNode analysis = reply.path("analysis");
        assertEquals(3, analysis.path("messages").asInt());
        assertEquals(1, analysis.path("failed").asInt());
        assertEquals(1, analysis.path("failedByOutput").path("o1").asInt());
        assertEquals(1_000, analysis.path("durationMs").asLong());
        assertEquals("t", analysis.path("numbers").get(0).path("name").asText());
        assertEquals(20.5, analysis.path("numbers").get(0).path("avg").asDouble(), 1e-9);

        send("GET_REPLAY_ANALYSIS", "analysis-2", "{\"fromN\":2,\"toN\":3,\"flows\":[\"f2\"]}");
        JsonNode range = awaitReply("analysis-2").path("payload").path("analysis");
        assertEquals(1, range.path("messages").asInt());
        assertEquals("p", range.path("numbers").get(0).path("name").asText());

        send("GET_REPLAY_ANALYSIS", "analysis-3", "{\"fromN\":3,\"toN\":2}");
        assertEquals("INVALID_PAYLOAD", reply("analysis-3").path("payload").path("code").asText());
    }

    @Test
    public void theSimulationCannotStartWhileARecordingIsOpen() throws Exception {
        open(recording());

        send("START_SYSTEM", "start-1", "{}");
        assertEquals("REPLAY_MODE_ACTIVE", reply("start-1").path("payload").path("code").asText());
        send("START_GROUP", "start-2", "{\"groupId\":\"g1\"}");
        assertEquals("REPLAY_MODE_ACTIVE", reply("start-2").path("payload").path("code").asText());
        assertFalse(server.bridgeContext.isSystemRunning());

        send("CLOSE_RECORDING", "close-1", "{}");
        assertEquals("recording_closed", reply("close-1").path("payload").path("result").asText());
        assertEquals(1, broadcasts("RECORDING_CLOSED").size());
        send("GET_INITIAL_STATE", "init-2", "{}");
        assertTrue(reply("init-2").path("payload").path("replay").isNull());

        send("START_SYSTEM", "start-3", "{}");
        assertEquals("system_started", reply("start-3").path("payload").path("result").asText());
    }

    @Test
    public void refusesFilesThatAreNotRecordingsOrDoNotExist() throws Exception {
        Path fake = Files.writeString(folder.resolve("fake" + RecordingFormat.EXTENSION), "not gzip");
        send("OPEN_RECORDING", "bad-1", "{\"filePath\":\"" + json(fake) + "\"}");
        assertEquals("INVALID_RECORDING_FILE", awaitReply("bad-1").path("payload").path("code").asText());

        send("OPEN_RECORDING", "bad-2", "{\"filePath\":\"" + json(folder.resolve("missing.gsrec")) + "\"}");
        assertEquals("FILE_NOT_FOUND", reply("bad-2").path("payload").path("code").asText());

        send("OPEN_RECORDING", "bad-3", "{}");
        assertEquals("INVALID_PAYLOAD", reply("bad-3").path("payload").path("code").asText());

        send("GET_REPLAY_MESSAGES", "bad-4", "{}");
        assertEquals("NO_RECORDING_OPEN", reply("bad-4").path("payload").path("code").asText());
        assertTrue(broadcasts("RECORDING_OPENED").isEmpty());
    }

    @Test
    public void aRecordingCannotBeOpenedWhileTheSimulationRuns() throws Exception {
        Path file = recording();
        send("START_SYSTEM", "start-1", "{}");

        send("OPEN_RECORDING", "open-2", "{\"filePath\":\"" + json(file) + "\"}");

        assertEquals("SIMULATION_RUNNING", reply("open-2").path("payload").path("code").asText());
    }

    @Test
    public void aRecordingSentFromOutsideGoesToTheWindowWithoutReadingIt() throws Exception {
        // A double click on a .gsrec while GenSynth is open: the window opens it in replay mode
        Path file = recording();
        server.setWindowActivator(() -> { });
        send("GET_INITIAL_STATE", "init-1", "{}");

        send("REQUEST_OPEN_PROJECT", "req-1", "{\"filePath\":\"" + json(file) + "\"}");

        assertEquals("open_project_requested", reply("req-1").path("payload").path("result").asText());
        JsonNode request = broadcasts("OPEN_PROJECT_REQUESTED").get(0);
        assertEquals(file.toString(), request.path("payload").path("filePath").asText());

        send("REQUEST_OPEN_PROJECT", "req-2", "{\"filePath\":\"" + json(folder.resolve("gone.gsrec")) + "\"}");
        assertEquals("LOAD_FAILED", reply("req-2").path("payload").path("code").asText());
    }

    @Test
    public void aReplayToAnOutputWhosePasswordWasNotSavedAsksForIt() throws Exception {
        open(recording());

        send("START_REPLAY", "no-password", "{\"speed\":\"max\"}");
        JsonNode error = awaitReply("no-password").path("payload");
        assertEquals("PASSWORD_REQUIRED", error.path("code").asText());
        assertEquals("o1", error.path("details").path("outputId").asText());
        assertTrue(error.path("message").asText().contains("broker"));
        assertEquals("idle", server.replayEngine.status().state());
    }
}
