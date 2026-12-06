package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.recording.RecordedMessage;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingIndex;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * REC: a run of the simulation recorded in a .gsrec file, from START to STOP.
 */
public class RecordingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UiBridgeWebSocketServer server;
    private WebSocket conn;
    private Path outputDir;
    private Path recordings;

    @Before
    public void setUp() throws Exception {
        outputDir = Files.createTempDirectory("gensynth-rec-out-");
        recordings = Files.createTempDirectory("gensynth-rec-");
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        conn = mock(WebSocket.class);
        when(conn.isOpen()).thenReturn(true);
    }

    @After
    public void tearDown() {
        server.shutdown();
    }

    private void send(String type, String commandId, String payload) {
        // As the desktop window: broadcasts (RECORDING_SAVED, RECORDING_STATUS) reach it too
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

    private JsonNode reply(String type, String commandId) throws Exception {
        return sent().stream().filter(m -> type.equals(m.path("type").asText()) && commandId.equals(m.path("commandId").asText()))
            .findFirst().orElse(null);
    }

    private List<JsonNode> broadcasts(String type) throws Exception {
        return sent().stream().filter(m -> type.equals(m.path("type").asText())).toList();
    }

    private static String json(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    /**
     * Two groups whose three flows send to one File Output ("lecturas"); flow Temperatura uses the
     * list variable "estado". An unused RabbitMQ output carries a password.
     */
    private void importPlant() throws Exception {
        String flow = "{\"id\": \"%s\", \"name\": \"%s\", \"technology\": \"file\", \"template\": \"%s\", \"format\": \"json\", \"outputId\": \"o1\"}";
        server.stateCommandHandler.importProject(MAPPER.readTree("""
            {"groups": [
              {"id": "g1", "name": "Planta A", "flows": [%s, %s]},
              {"id": "g2", "name": "Planta B", "flows": [%s]}],
             "outputs": [{"id": "o1", "name": "lecturas", "technology": "file", "connectorConfig": {"outputDir": "%s"}},
                         {"id": "o2", "name": "cola", "technology": "rabbitmq",
                          "connectorConfig": {"host": "localhost", "password": "s3cret"}}],
             "variables": [{"id": "v1", "name": "estado", "scope": "local", "groupId": "g1", "flowId": "fa", "type": "list",
                            "config": {"selectionStrategy": "RANDOM", "items": [{"id": "i1", "value": "OK"}]}}],
             "settings": {"tick": {"mode": "FIXED_RATE", "value": 10, "unit": "MILLISECONDS"}}}
            """.formatted(flow.formatted("fa", "Temperatura", "{\\\"n\\\":{{n}},\\\"estado\\\":\\\"{{estado}}\\\"}"),
                flow.formatted("fb", "Presion", "{\\\"n\\\":{{n}}}"),
                flow.formatted("fc", "Caudal", "{\\\"n\\\":{{n}}}"),
                json(outputDir))), false);
    }

    private void arm(String file, String results) {
        send("UPDATE_RECORDING", "arm", "{\"enabled\":true,\"path\":\"" + json(recordings.resolve(file))
            + "\",\"results\":" + results + ",\"projectName\":\"planta\"}");
    }

    private long sentBy(String groupId, int flow) {
        return server.groupsById.get(groupId).flows.get(flow).sent.get();
    }

    @Test
    public void recordsARunInTheOrderTheOutputReceivedItsMessages() throws Exception {
        importPlant();
        arm("run.gsrec", "[\"sent\",\"failed\"]");
        assertEquals("armed", reply("CONNECTION_STATUS", "arm").path("payload").path("recording").path("state").asText());

        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g1", 0) >= 5 && sentBy("g2", 0) >= 5);
        // A pause keeps the file open: the group goes on writing to it after RESUME
        send("PAUSE_GROUP", "pause", "{\"groupId\":\"g1\"}");
        long pausedAt = sentBy("g1", 0);
        send("START_GROUP", "resume", "{\"groupId\":\"g1\"}");
        eventually().until(() -> sentBy("g1", 0) >= pausedAt + 5);
        send("STOP_SYSTEM", "stop", "{}");

        Path file = recordings.resolve("run.gsrec");
        assertTrue(Files.exists(file));
        JsonNode saved = broadcasts("RECORDING_SAVED").get(0).path("payload");
        assertEquals(file.toString(), saved.path("path").asText());
        // REC stays armed for the next run
        assertEquals("armed", server.recorder.status().state());

        List<RecordedMessage> recorded = new ArrayList<>();
        try (RecordingIndex index = RecordingIndex.open(file, recordings.resolve("cache"), new RecordingCodec())) {
            for (int i = 0; i < index.size(); i++) {
                recorded.add(index.message(i));
            }
            assertEquals("planta", index.header().path("project").asText());
            assertEquals(List.of("sent", "failed"), MAPPER.convertValue(index.header().path("results"), List.class));
            assertEquals(index.size(), index.footer().path("messages").asLong());
        }
        assertEquals(saved.path("messages").asLong(), recorded.size());
        long previousTime = 0;
        for (int i = 0; i < recorded.size(); i++) {
            RecordedMessage message = recorded.get(i);
            assertEquals(i + 1, message.n());
            assertTrue("times go forward", message.time() >= previousTime);
            previousTime = message.time();
            assertEquals("o1", message.outputId());
            assertEquals(RecordedResult.SENT, message.result());
        }
        assertTrue(recorded.stream().anyMatch(m -> "fa".equals(m.flowId()) && "OK".equals(m.values().get("estado"))));
        assertTrue(recorded.stream().anyMatch(m -> "g2".equals(m.groupId())));

        // The output file holds exactly the recorded texts, in the same order
        Path outputFile;
        try (Stream<Path> files = Files.list(outputDir)) {
            outputFile = files.filter(p -> p.toString().endsWith(".json")).findFirst().orElseThrow();
        }
        JsonNode written = MAPPER.readTree(outputFile.toFile());
        assertEquals(written.size(), recorded.size());
        for (int i = 0; i < recorded.size(); i++) {
            assertEquals(written.get(i), MAPPER.readTree(recorded.get(i).text()));
        }
    }

    @Test
    public void eachRunWritesANewFileAndPasswordsAreNotSaved() throws Exception {
        importPlant();
        arm("run.gsrec", "[\"sent\"]");
        for (int run = 0; run < 2; run++) {
            send("START_SYSTEM", "start" + run, "{}");
            long before = sentBy("g2", 0);
            eventually().until(() -> sentBy("g2", 0) >= before + 3);
            send("STOP_SYSTEM", "stop" + run, "{}");
        }
        assertTrue(Files.exists(recordings.resolve("run.gsrec")));
        assertTrue(Files.exists(recordings.resolve("run_2.gsrec")));
        assertEquals(2, broadcasts("RECORDING_SAVED").size());

        try (RecordingIndex index = RecordingIndex.open(recordings.resolve("run_2.gsrec"), recordings.resolve("cache"), new RecordingCodec())) {
            JsonNode rabbit = index.header().path("outputs").get(1);
            assertEquals("cola", rabbit.path("name").asText());
            assertTrue(rabbit.path("connectorConfig").path("password").isNull());
            assertEquals("localhost", rabbit.path("connectorConfig").path("host").asText());
            assertEquals("password", rabbit.path("secretFields").get(0).asText());
            assertFalse(Files.readString(recordings.resolve("run_2.gsrec"), java.nio.charset.StandardCharsets.ISO_8859_1).contains("s3cret"));
        }
    }

    @Test
    public void keepsOnlyTheChosenResults() throws Exception {
        importPlant();
        arm("failed.gsrec", "[\"failed\"]");
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g2", 0) >= 3);
        send("STOP_SYSTEM", "stop", "{}");
        try (RecordingIndex index = RecordingIndex.open(recordings.resolve("failed.gsrec"), recordings.resolve("cache"), new RecordingCodec())) {
            assertEquals(0, index.size());
            assertEquals(List.of("failed"), MAPPER.convertValue(index.header().path("results"), List.class));
        }
    }

    @Test
    public void withoutRecNothingIsWritten() throws Exception {
        importPlant();
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g2", 0) >= 3);
        send("STOP_SYSTEM", "stop", "{}");
        assertTrue(broadcasts("RECORDING_SAVED").isEmpty());
        try (Stream<Path> files = Files.list(recordings)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    public void recIsChangedOnlyWhileStoppedAndNeedsAFullPathAndResults() throws Exception {
        importPlant();
        send("UPDATE_RECORDING", "relative", "{\"enabled\":true,\"path\":\"run.gsrec\"}");
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "relative").path("payload").path("code").asText());
        send("UPDATE_RECORDING", "none", "{\"enabled\":true,\"path\":\"" + json(recordings.resolve("a.gsrec")) + "\",\"results\":[]}");
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "none").path("payload").path("code").asText());
        send("UPDATE_RECORDING", "bad", "{\"enabled\":true,\"path\":\"" + json(recordings.resolve("a.gsrec")) + "\",\"results\":[\"lost\"]}");
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "bad").path("payload").path("code").asText());

        // The extension is added when missing
        send("UPDATE_RECORDING", "ok", "{\"enabled\":true,\"path\":\"" + json(recordings.resolve("plain")) + "\"}");
        JsonNode status = reply("CONNECTION_STATUS", "ok").path("payload").path("recording");
        assertEquals(recordings.resolve("plain.gsrec").toString(), status.path("path").asText());
        assertEquals(List.of("sent", "failed"), MAPPER.convertValue(status.path("results"), List.class));

        send("START_SYSTEM", "start", "{}");
        send("UPDATE_RECORDING", "busy", "{\"enabled\":false}");
        assertEquals("SIMULATION_RUNNING", reply("ERROR", "busy").path("payload").path("code").asText());
        assertEquals("recording", server.recorder.status().state());
        send("STOP_SYSTEM", "stop", "{}");

        send("UPDATE_RECORDING", "off", "{\"enabled\":false}");
        assertEquals("off", reply("CONNECTION_STATUS", "off").path("payload").path("recording").path("state").asText());
    }
}
