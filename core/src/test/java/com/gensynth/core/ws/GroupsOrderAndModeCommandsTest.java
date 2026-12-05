package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.model.GroupDefinition;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.ProjectSettings;
import com.gensynth.core.model.TickSettings;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * How the groups run relative to each other: the groups mode of UPDATE_SETTINGS, the order of
 * REORDER_GROUPS and the start delay of CREATE_GROUP / UPDATE_GROUP_CONFIG, and how they are saved.
 */
public class GroupsOrderAndModeCommandsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UiBridgeWebSocketServer server;
    private WebSocket conn;

    @Before
    public void setUp() throws Exception {
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        server.stateCommandHandler.importProject(MAPPER.readTree("""
                {"groups": [
                  {"id": "g1", "name": "One", "flows": []},
                  {"id": "g2", "name": "Two", "flows": []},
                  {"id": "g3", "name": "Three", "flows": []}],
                 "variables": []}
                """), false);
        conn = mock(WebSocket.class);
        when(conn.isOpen()).thenReturn(true);
    }

    @After
    public void tearDown() {
        server.shutdown();
    }

    private void send(String type, String commandId, String payload) {
        server.onMessage(conn, "{\"type\":\"" + type + "\",\"commandId\":\"" + commandId
            + "\",\"protocolVersion\":\"1.0.0\",\"payload\":" + payload + "}");
    }

    private JsonNode reply(String type, String commandId) throws Exception {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(conn, atLeastOnce()).send(captor.capture());
        List<JsonNode> messages = new ArrayList<>();
        for (String message : captor.getAllValues()) {
            messages.add(MAPPER.readTree(message));
        }
        for (JsonNode message : messages) {
            if (type.equals(message.path("type").asText()) && commandId.equals(message.path("commandId").asText())) {
                return message;
            }
        }
        return null;
    }

    private List<String> groupOrder() {
        return new ArrayList<>(server.groupsById.keySet());
    }

    @Test
    public void updateSettingsChangesTheGroupsModeAndKeepsTheTick() throws Exception {
        send("UPDATE_SETTINGS", "tick", "{\"tick\":{\"mode\":\"FIXED_RATE\",\"value\":250,\"unit\":\"MILLISECONDS\"}}");
        send("UPDATE_SETTINGS", "mode", "{\"groupsMode\":\"sequential\"}");

        JsonNode ack = reply("CONNECTION_STATUS", "mode");
        assertNotNull(ack);
        assertEquals("sequential", ack.path("payload").path("settings").path("groupsMode").asText());
        assertEquals(250, ack.path("payload").path("settings").path("tick").path("value").asInt());
        assertEquals(OutputMode.SEQUENTIAL, server.groupsMode);
        assertEquals(250, server.tickClock.getSettings().value());

        // A tick change keeps the groups mode
        send("UPDATE_SETTINGS", "tick2", "{\"tick\":{\"mode\":\"FIXED_RATE\",\"value\":2,\"unit\":\"SECONDS\"}}");
        assertEquals(OutputMode.SEQUENTIAL, server.groupsMode);
    }

    @Test
    public void anInvalidGroupsModeChangesNothing() throws Exception {
        send("UPDATE_SETTINGS", "bad", "{\"groupsMode\":\"round-robin\",\"tick\":{\"mode\":\"FIXED_RATE\",\"value\":5,\"unit\":\"SECONDS\"}}");
        send("UPDATE_SETTINGS", "number", "{\"groupsMode\":1}");

        assertEquals("INVALID_PAYLOAD", reply("ERROR", "bad").path("payload").path("code").asText());
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "number").path("payload").path("code").asText());
        assertEquals(OutputMode.PARALLEL, server.groupsMode);
        assertEquals(TickSettings.defaults(), server.tickClock.getSettings());
    }

    @Test
    public void reorderGroupsPutsTheListedGroupsFirst() throws Exception {
        send("REORDER_GROUPS", "order", "{\"groupIds\":[\"g3\",\"unknown\",\"g1\",\"g3\"]}");

        assertNotNull(reply("CONNECTION_STATUS", "order"));
        assertEquals(List.of("g3", "g1", "g2"), groupOrder());

        send("REORDER_GROUPS", "bad", "{\"groupIds\":\"g1\"}");
        send("REORDER_GROUPS", "missing", "{}");
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "bad").path("payload").path("code").asText());
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "missing").path("payload").path("code").asText());
        assertEquals(List.of("g3", "g1", "g2"), groupOrder());
    }

    @Test
    public void startDelayIsValidatedSetAndCloned() throws Exception {
        send("CREATE_GROUP", "create", "{\"name\":\"Late\",\"groupId\":\"g4\",\"startDelayTicks\":5}");
        send("CREATE_GROUP", "negative", "{\"name\":\"Bad\",\"startDelayTicks\":-1}");
        send("UPDATE_GROUP_CONFIG", "update", "{\"groupId\":\"g1\",\"startDelayTicks\":2}");
        send("UPDATE_GROUP_CONFIG", "decimal", "{\"groupId\":\"g1\",\"startDelayTicks\":1.5,\"name\":\"Renamed\"}");
        send("CLONE_GROUP", "clone", "{\"groupId\":\"g4\",\"count\":1}");

        assertEquals(5, server.groupsById.get("g4").startDelayTicks);
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "negative").path("payload").path("code").asText());
        assertEquals(2, server.groupsById.get("g1").startDelayTicks);
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "decimal").path("payload").path("code").asText());
        assertEquals("a rejected update changes nothing", "One", server.groupsById.get("g1").name);
        GroupRuntime clone = server.groupsById.values().stream().filter(g -> g.name.startsWith("Late (Clone"))
            .findFirst().orElseThrow();
        assertEquals(5, clone.startDelayTicks);
        assertEquals(5, server.groupsById.get("g4").toPayload().get("startDelayTicks"));
    }

    @Test
    public void groupsModeAndStartDelayAreSavedWithTheProject() {
        ProjectSettings settings = new ProjectSettings(TickSettings.defaults(), OutputMode.SEQUENTIAL);
        assertEquals(settings, ProjectSettings.fromPayload(settings.toPayload()));
        assertEquals("projects without it run the groups in parallel",
            OutputMode.PARALLEL, ProjectSettings.fromPayload(Map.of("tick", TickSettings.defaults().toPayload())).groupsMode());
        assertEquals(OutputMode.SEQUENTIAL,
            ProjectSettings.fromPayload(Map.of("groupsMode", "sequential")).groupsMode());

        GroupDefinition group = new GroupDefinition("g", "G", "", 1, "parallel");
        group.setStartDelayTicks(7);
        assertEquals(7, GroupDefinition.fromPayload(new java.util.HashMap<>(group.toPayload())).getStartDelayTicks());
        Map<String, Object> old = new java.util.HashMap<>(group.toPayload());
        old.remove("startDelayTicks");
        assertEquals(0, GroupDefinition.fromPayload(old).getStartDelayTicks());
        group.setStartDelayTicks(-3);
        assertEquals(0, group.getStartDelayTicks());
    }

    @Test
    public void sequentialGroupsWriteEveryTickGroupByGroupEndToEnd() throws Exception {
        java.nio.file.Path outputDir = java.nio.file.Files.createTempDirectory("gensynth-groups-mode-");
        String output = outputDir.toString().replace("\\", "\\\\");
        // Both flows send to one shared output, so their lines end in one file
        String flow = "{\"id\": \"%s\", \"name\": \"%s\", \"technology\": \"file\", \"template\": \"%s\", "
            + "\"format\": \"plain\", \"outputId\": \"o\"}";
        server.stateCommandHandler.importProject(MAPPER.readTree("""
                {"groups": [
                  {"id": "a", "name": "First", "outputMode": "parallel", "flows": [%s]},
                  {"id": "b", "name": "Second", "outputMode": "parallel", "flows": [%s]}],
                 "outputs": [{"id": "o", "name": "all", "technology": "file", "connectorConfig": {"outputDir": "%s"}}],
                 "variables": [],
                 "settings": {"tick": {"mode": "FIXED_RATE", "value": 5, "unit": "MILLISECONDS"}, "groupsMode": "sequential"}}
                """.formatted(flow.formatted("fa", "A", "first"), flow.formatted("fb", "B", "second"), output)), false);
        assertEquals(OutputMode.SEQUENTIAL, server.groupsMode);

        send("START_SYSTEM", "start", "{}");
        com.gensynth.core.TestWaits.eventually().until(() -> server.totalMessages.get() >= 40);
        send("STOP_SYSTEM", "stop", "{}");

        List<String> lines = java.nio.file.Files.readAllLines(
            com.gensynth.core.TestFiles.dated(outputDir, "all", ".txt"));
        assertEquals("one line per message", server.totalMessages.get(), lines.size());
        for (int i = 0; i < lines.size(); i++) {
            assertEquals("line " + (i + 1) + " of " + lines, i % 2 == 0 ? "first" : "second", lines.get(i));
        }
    }
}
