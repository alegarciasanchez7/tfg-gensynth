package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.recording.RecordedMessage;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingIndex;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.gensynth.core.TestWaits.awaitSettled;
import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PAUSE_SYSTEM and RESUME_SYSTEM: a paused simulation stops sending and ticking, and resuming
 * carries on the same run (same output files, same recording, same tick count).
 */
public class SystemPauseTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UiBridgeWebSocketServer server;
    private WebSocket conn;
    private Path outputDir;
    private Path recordings;

    @Before
    public void setUp() throws Exception {
        outputDir = Files.createTempDirectory("gensynth-pause-out-");
        recordings = Files.createTempDirectory("gensynth-pause-rec-");
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        conn = mock(WebSocket.class);
        when(conn.isOpen()).thenReturn(true);
        importProject();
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
            .filter(m -> "CONNECTION_STATUS".equals(m.path("type").asText()) || "ERROR".equals(m.path("type").asText()))
            .findFirst().orElseThrow();
    }

    private String systemStatus() {
        return (String) server.systemCommandHandler.buildSystemStatusPayload(null).get("status");
    }

    private static String json(Path path) {
        return path.toString().replace("\\", "\\\\");
    }

    /** Two groups, each with one flow writing a File Output, ticking every 10 ms. */
    private void importProject() throws Exception {
        String flow = "{\"id\": \"%s\", \"name\": \"%s\", \"technology\": \"file\", \"template\": \"{\\\"n\\\":1}\", \"format\": \"json\", \"outputId\": \"%s\"}";
        server.stateCommandHandler.importProject(MAPPER.readTree("""
            {"groups": [
              {"id": "g1", "name": "A", "flows": [%s]},
              {"id": "g2", "name": "B", "flows": [%s]}],
             "outputs": [{"id": "o1", "name": "a", "technology": "file", "connectorConfig": {"outputDir": "%s"}},
                         {"id": "o2", "name": "b", "technology": "file", "connectorConfig": {"outputDir": "%s"}}],
             "settings": {"tick": {"mode": "FIXED_RATE", "value": 10, "unit": "MILLISECONDS"}}}
            """.formatted(flow.formatted("fa", "Fa", "o1"), flow.formatted("fb", "Fb", "o2"),
                json(outputDir), json(outputDir))), false);
    }

    private long sentBy(String groupId) {
        return server.groupsById.get(groupId).flows.get(0).sent.get();
    }

    private long outputFiles() throws Exception {
        try (Stream<Path> files = Files.list(outputDir)) {
            return files.count();
        }
    }

    @Test
    public void pauseStopsSendingAndResumeCarriesOnTheSameRun() throws Exception {
        send("UPDATE_RECORDING", "arm", "{\"enabled\":true,\"path\":\"" + json(recordings.resolve("run.gsrec"))
            + "\",\"results\":[\"sent\"],\"projectName\":\"p\"}");
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g1") >= 5 && sentBy("g2") >= 5);
        String session = server.currentOutputDir;

        send("PAUSE_SYSTEM", "pause", "{}");
        assertEquals("system_paused", reply("pause").path("payload").path("result").asText());
        assertEquals("paused", systemStatus());
        assertEquals("paused", server.groupsById.get("g1").status);
        // Nothing is sent and the clock does not tick while paused
        awaitSettled(() -> sentBy("g1") + sentBy("g2"), Duration.ofMillis(100));
        long ticksAtPause = server.tickClock.getTickCount();
        long sentAtPause = sentBy("g1");
        awaitSettled(server.tickClock::getTickCount, Duration.ofMillis(100));
        assertEquals(ticksAtPause, server.tickClock.getTickCount());
        assertEquals("recording", server.recorder.status().state());

        send("RESUME_SYSTEM", "resume", "{}");
        assertEquals("system_resumed", reply("resume").path("payload").path("result").asText());
        assertEquals("running", systemStatus());
        eventually().until(() -> sentBy("g1") >= sentAtPause + 5);
        assertEquals("the same session goes on", session, server.currentOutputDir);
        assertEquals("each output keeps writing its file", 2, outputFiles());
        send("STOP_SYSTEM", "stop", "{}");

        // One recording with both parts of the run, its ticks going on from where they paused
        try (Stream<Path> files = Files.list(recordings)) {
            assertEquals(1, files.filter(p -> p.toString().endsWith(".gsrec")).count());
        }
        List<RecordedMessage> recorded = new ArrayList<>();
        try (RecordingIndex index = RecordingIndex.open(recordings.resolve("run.gsrec"), recordings.resolve("cache"), new RecordingCodec())) {
            for (int i = 0; i < index.size(); i++) {
                recorded.add(index.message(i));
            }
        }
        long previousTick = 0;
        for (RecordedMessage message : recorded) {
            assertTrue("ticks go forward", message.tick() >= previousTick);
            previousTick = message.tick();
        }
        long firstTickAfterPause = recorded.stream().mapToLong(RecordedMessage::tick)
            .filter(tick -> tick > ticksAtPause).min().orElseThrow();
        assertEquals("the ticks do not jump over the pause", ticksAtPause + 1, firstTickAfterPause);
    }

    @Test
    public void startWhilePausedResumesAndStopWhilePausedEndsTheRun() throws Exception {
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g1") >= 3);
        String session = server.currentOutputDir;
        send("PAUSE_SYSTEM", "pause", "{}");
        send("PAUSE_SYSTEM", "pause-again", "{}");
        assertEquals("pausing twice is harmless", "ok", reply("pause-again").path("payload").path("status").asText());

        send("START_SYSTEM", "start-again", "{}");
        assertEquals("running", systemStatus());
        assertEquals("no new session folder", session, server.currentOutputDir);
        long resumedAt = sentBy("g1");
        eventually().until(() -> sentBy("g1") >= resumedAt + 3);
        assertEquals(2, outputFiles());

        send("PAUSE_SYSTEM", "pause2", "{}");
        send("STOP_SYSTEM", "stop", "{}");
        assertEquals("stopped", systemStatus());
        assertEquals("stopped", server.groupsById.get("g1").status);
        assertFalse(server.tickClock.isRunning());
    }

    @Test
    public void stoppingOneGroupWhilePausedKeepsTheOthersPaused() throws Exception {
        send("START_SYSTEM", "start", "{}");
        eventually().until(() -> sentBy("g2") >= 3);
        send("PAUSE_SYSTEM", "pause", "{}");
        send("STOP_GROUP", "stop-a", "{\"groupId\":\"g1\"}");
        assertEquals("paused", systemStatus());

        send("RESUME_SYSTEM", "resume", "{}");
        long resumedAt = sentBy("g2");
        eventually().until(() -> sentBy("g2") >= resumedAt + 3);
        assertEquals("stopped", server.groupsById.get("g1").status);
    }

    @Test
    public void pauseAndResumeAreRefusedWhileStopped() throws Exception {
        send("PAUSE_SYSTEM", "pause", "{}");
        send("RESUME_SYSTEM", "resume", "{}");
        assertEquals("SIMULATION_NOT_RUNNING", reply("pause").path("payload").path("code").asText());
        assertEquals("SIMULATION_NOT_RUNNING", reply("resume").path("payload").path("code").asText());
        assertEquals("stopped", systemStatus());
    }
}
