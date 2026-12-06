package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.TestFiles;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import com.gensynth.core.ws.handler.FlowCommandHandler;
import com.gensynth.core.ws.handler.OutputCommandHandler;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Outputs: a connector set up once that every flow sends through; the flows of one output, of any
 * group, share one session. The commands that manage them, how flows of older projects get one,
 * the start checks and the live monitor of what they send.
 */
public class SharedOutputsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UiBridgeWebSocketServer server;
    private WebSocket conn;
    private Path outputDir;

    @Before
    public void setUp() throws Exception {
        outputDir = Files.createTempDirectory("gensynth-shared-outputs-");
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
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

    private String json(String path) {
        return path.replace("\\", "\\\\");
    }

    /**
     * Two groups whose flows send to the output "lecturas" (File Output); a third flow, saved as
     * before outputs existed with a connector of its own, gets an output of its own when loaded.
     */
    private void importPlant(String formatOfB) throws Exception {
        String flow = "{\"id\": \"%s\", \"name\": \"%s\", \"technology\": \"file\", \"template\": \"%s\", \"format\": \"%s\", \"outputId\": \"o1\"}";
        server.stateCommandHandler.importProject(MAPPER.readTree("""
            {"groups": [
              {"id": "g1", "name": "Planta A", "flows": [%s]},
              {"id": "g2", "name": "Planta B", "flows": [%s,
                 {"id": "own", "name": "Caudal", "technology": "file", "template": "c", "format": "plain",
                  "connectorConfig": {"outputDir": "%s"}}]}],
             "outputs": [{"id": "o1", "name": "lecturas", "technology": "file", "connectorConfig": {"outputDir": "%s"}}],
             "variables": [],
             "settings": {"tick": {"mode": "FIXED_RATE", "value": 20, "unit": "MILLISECONDS"}}}
            """.formatted(flow.formatted("fa", "Temperatura", "{\\\"t\\\":{{n}}}", "json"),
                flow.formatted("fb", "Presion", "csv".equals(formatOfB) ? "{{n}},1" : "{\\\"p\\\":{{n}}}", formatOfB),
                json(outputDir.toString()), json(outputDir.toString()))), false);
    }

    @Test
    public void createUpdateAndDeleteAnOutput() throws Exception {
        send("CREATE_OUTPUT", "create", "{\"name\":\" lecturas \",\"technology\":\"file\",\"connectorConfig\":{\"fileName\":\"x\"}}");
        JsonNode created = reply("CONNECTION_STATUS", "create");
        String id = created.path("payload").path("id").asText();
        assertEquals("lecturas", server.outputsById.get(id).getName());

        send("CREATE_OUTPUT", "duplicate", "{\"name\":\"LECTURAS\",\"technology\":\"file\"}");
        send("CREATE_OUTPUT", "unknown", "{\"name\":\"otra\",\"technology\":\"nope\"}");
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "duplicate").path("payload").path("code").asText());
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "unknown").path("payload").path("code").asText());

        send("UPDATE_OUTPUT", "update", "{\"outputId\":\"" + id + "\",\"name\":\"medidas\",\"connectorConfig\":{\"fileName\":\"y\"}}");
        assertEquals("medidas", server.outputsById.get(id).getName());
        assertEquals("y", server.outputsById.get(id).getConnectorConfig().get("fileName"));

        send("DELETE_OUTPUT", "delete", "{\"outputId\":\"" + id + "\"}");
        assertNotNull(reply("CONNECTION_STATUS", "delete"));
        assertTrue(server.outputsById.isEmpty());
    }

    @Test
    public void anOutputInUseCannotBeDeletedAndTheErrorNamesItsFlows() throws Exception {
        importPlant("json");

        send("DELETE_OUTPUT", "delete", "{\"outputId\":\"o1\"}");

        JsonNode error = reply("ERROR", "delete").path("payload");
        assertEquals("OUTPUT_IN_USE", error.path("code").asText());
        assertEquals(OutputCommandHandler.inUseMessage("lecturas", 2), error.path("message").asText());
        List<String> flows = new ArrayList<>();
        error.path("details").path("flows").forEach(f -> flows.add(f.path("groupName").asText() + "/" + f.path("flowName").asText()));
        assertEquals(List.of("Planta A/Temperatura", "Planta B/Presion"), flows);
        assertTrue(server.outputsById.containsKey("o1"));
    }

    @Test
    public void everyFlowSendsToAnOutput() throws Exception {
        importPlant("json");
        // The flow saved with a connector of its own got an output named after it, with its settings
        com.gensynth.core.ws.runtime.FlowRuntime own = server.groupsById.get("g2").flows.get(1);
        com.gensynth.core.model.SharedOutput ownOutput = server.outputsById.get(own.outputId);
        assertEquals("Caudal", ownOutput.getName());
        assertEquals(outputDir.toString(), ownOutput.getConnectorConfig().get("outputDir"));

        send("UPDATE_FLOW_CONFIG", "unknown", "{\"groupId\":\"g2\",\"flowId\":\"own\",\"outputId\":\"missing\"}");
        send("UPDATE_FLOW_CONFIG", "point", "{\"groupId\":\"g2\",\"flowId\":\"own\",\"outputId\":\"o1\"}");
        String afterPoint = own.outputId;
        send("UPDATE_FLOW_CONFIG", "none", "{\"groupId\":\"g2\",\"flowId\":\"fb\",\"outputId\":null}");
        send("UPDATE_FLOW_CONFIG", "connector", "{\"groupId\":\"g2\",\"flowId\":\"fb\",\"connectorConfig\":{\"fileName\":\"x\"}}");
        send("CREATE_FLOW", "create", "{\"groupId\":\"g1\",\"name\":\"Nuevo\",\"outputId\":\"o1\"}");
        send("CREATE_FLOW", "createOwn", "{\"groupId\":\"g1\",\"name\":\"Caudal\",\"technology\":\"file\",\"connectorConfig\":{\"fileName\":\"c\"}}");

        assertEquals("INVALID_PAYLOAD", reply("ERROR", "unknown").path("payload").path("code").asText());
        assertEquals("o1", afterPoint);
        assertEquals("A flow needs an output", reply("ERROR", "none").path("payload").path("message").asText());
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "connector").path("payload").path("code").asText());
        assertEquals("o1", server.groupsById.get("g2").flows.get(0).outputId);
        assertEquals("o1", server.groupsById.get("g1").flows.get(1).outputId);
        // Created with connector settings and no output: an output of its own ("Caudal" is taken)
        com.gensynth.core.model.SharedOutput created = server.outputsById.get(server.groupsById.get("g1").flows.get(2).outputId);
        assertEquals("Planta A - Caudal", created.getName());
        assertEquals("c", created.getConnectorConfig().get("fileName"));
    }

    @Test
    public void clonesSendToTheOutputOfTheOriginal() throws Exception {
        importPlant("json");

        send("CLONE_FLOW", "flow", "{\"groupId\":\"g1\",\"flowId\":\"fa\",\"count\":2}");
        send("CLONE_GROUP", "group", "{\"groupId\":\"g2\",\"count\":1}");

        assertTrue(server.groupsById.get("g1").flows.stream().allMatch(flow -> "o1".equals(flow.outputId)));
        com.gensynth.core.ws.runtime.GroupRuntime clone = server.groupsById.values().stream()
            .filter(group -> !List.of("g1", "g2").contains(group.id)).findFirst().orElseThrow();
        List<com.gensynth.core.ws.runtime.FlowRuntime> original = server.groupsById.get("g2").flows;
        for (int i = 0; i < original.size(); i++) {
            assertEquals(original.get(i).outputId, clone.flows.get(i).outputId);
        }
        assertEquals("no output is created for a clone", 2, server.outputsById.size());
    }

    @Test
    public void flowsOfOlderProjectsKeepWritingTheirOwnFiles() throws Exception {
        // Before outputs, each group had its folder: the same flow name and File name in two groups
        String flow = "{\"id\": \"%s\", \"name\": \"Sensor\", \"technology\": \"file\", \"template\": \"x\","
            + " \"connectorConfig\": {\"fileName\": \"lecturas\"}}";
        server.stateCommandHandler.importProject(MAPPER.readTree(
            "{\"groups\": [{\"id\": \"g1\", \"name\": \"Planta A\", \"flows\": [" + flow.formatted("a") + "]},"
                + " {\"id\": \"g2\", \"name\": \"Planta B\", \"flows\": [" + flow.formatted("b") + "]}], \"variables\": []}"), false);

        com.gensynth.core.model.SharedOutput first = server.outputsById.get(server.groupsById.get("g1").flows.get(0).outputId);
        com.gensynth.core.model.SharedOutput second = server.outputsById.get(server.groupsById.get("g2").flows.get(0).outputId);
        assertEquals("Sensor", first.getName());
        assertEquals("lecturas", first.getConnectorConfig().get("fileName"));
        assertEquals("Planta B - Sensor", second.getName());
        assertEquals("the files no longer go into group folders, so they must not collide",
            "Planta B - lecturas", second.getConnectorConfig().get("fileName"));
    }

    @Test
    public void flowsOfTwoGroupsShareOneSessionAndOneFileClosedByTheLastOne() throws Exception {
        importPlant("json");

        send("START_GROUP", "a", "{\"groupId\":\"g1\"}");
        eventually().until(() -> server.groupsById.get("g1").flows.get(0).sent.get() >= 1);
        send("START_GROUP", "b", "{\"groupId\":\"g2\"}");
        eventually().until(() -> server.groupsById.get("g2").flows.get(0).sent.get() >= 5);
        assertEquals("one session for both flows", 2, server.sharedSessions.users("o1"));

        send("STOP_GROUP", "stopA", "{\"groupId\":\"g1\"}");
        assertEquals(1, server.sharedSessions.users("o1"));
        Path file = TestFiles.dated(outputDir, "lecturas", ".json");
        assertFalse("still open for the other group", Files.readString(file).endsWith("]"));
        send("STOP_GROUP", "stopB", "{\"groupId\":\"g2\"}");

        assertEquals(0, server.sharedSessions.users("o1"));
        JsonNode array = MAPPER.readTree(Files.readString(file));
        boolean temperatura = false;
        boolean presion = false;
        for (JsonNode message : array) {
            temperatura |= message.has("t");
            presion |= message.has("p");
        }
        assertTrue("one JSON array with the messages of both groups", temperatura && presion);
        assertTrue("the flow with an output of its own writes its own file, named after the output",
            Files.exists(TestFiles.dated(outputDir, "Caudal", ".txt")));
    }

    @Test
    public void startIsRefusedWhenTheFlowsOfAFileOutputUseDifferentFormats() throws Exception {
        importPlant("csv");

        send("START_GROUP", "start", "{\"groupId\":\"g1\"}");

        Map<String, String> formats = new LinkedHashMap<>();
        formats.put("Temperatura", "json");
        formats.put("Presion", "csv");
        JsonNode error = reply("ERROR", "start").path("payload");
        assertEquals(FlowCommandHandler.mixedFormatsMessage("lecturas", formats), error.path("message").asText());
        assertTrue(error.path("message").asText().contains("(Temperatura: JSON, Presion: CSV)"));
        assertEquals("stopped", server.groupsById.get("g1").status);
    }

    @Test
    public void projectFilesKeepTheOutputsAndWhereEachFlowSends() throws Exception {
        importPlant("json");
        Path file = outputDir.resolve("plant.gsynth");
        com.gensynth.core.persistence.JsonStateRepositoryImpl repository =
            new com.gensynth.core.persistence.JsonStateRepositoryImpl(outputDir.resolve("state").toString());
        List<com.gensynth.core.model.GroupDefinition> groups = new ArrayList<>();
        server.groupsById.values().forEach(g -> groups.add(g.toDefinition()));
        repository.exportState(file, groups, List.of(), new ArrayList<>(server.outputsById.values()),
            com.gensynth.core.model.ProjectSettings.defaults());

        JsonNode project = MAPPER.readTree(file.toFile());
        assertEquals("lecturas", project.path("outputs").get(0).path("name").asText());
        assertEquals("o1", project.path("groups").get(0).path("flows").get(0).path("outputId").asText());

        server.stateCommandHandler.importProject(MAPPER.readTree("{\"groups\": [], \"variables\": []}"), false);
        assertTrue("a project without outputs has none", server.outputsById.isEmpty());
        server.stateCommandHandler.importProject(project, false);
        assertEquals("lecturas", server.outputsById.get("o1").getName());
        assertEquals("o1", server.groupsById.get("g1").flows.get(0).outputId);

        repository.saveOutputs(new ArrayList<>(server.outputsById.values()));
        assertEquals("lecturas", repository.loadOutputs().get(0).getName());
    }

    @Test
    public void theMonitorShowsWhatEachOutputAndEachFlowSends() throws Exception {
        importPlant("json");
        send("START_GROUP", "a", "{\"groupId\":\"g1\"}");
        send("START_GROUP", "b", "{\"groupId\":\"g2\"}");
        eventually().until(() -> server.groupsById.get("g2").flows.get(1).sent.get() >= 3);

        send("SUBSCRIBE_OUTPUT_MONITOR", "watch", "{\"outputId\":\"o1\"}");
        send("SUBSCRIBE_OUTPUT_MONITOR", "watchOwn", "{\"flowId\":\"own\"}");
        long sentBefore = server.groupsById.get("g2").flows.get(1).sent.get();
        eventually().until(() -> server.groupsById.get("g2").flows.get(1).sent.get() > sentBefore);
        server.monitorCommandHandler.flush();
        send("STOP_SYSTEM", "stop", "{}");

        List<JsonNode> batches = sent().stream().filter(m -> "OUTPUT_MONITOR".equals(m.path("type").asText())).toList();
        JsonNode first = batches.stream().filter(b -> b.path("payload").has("outputId")).findFirst().orElseThrow().path("payload");
        assertTrue("the first batch is what is kept", first.path("reset").asBoolean());
        assertTrue(first.path("file").path("path").asText().contains("lecturas_"));
        List<String> flows = new ArrayList<>();
        long lastSeq = 0;
        for (JsonNode batch : batches) {
            if (!"o1".equals(batch.path("payload").path("outputId").asText())) {
                continue;
            }
            for (JsonNode message : batch.path("payload").path("messages")) {
                assertTrue("oldest first, never twice", message.path("seq").asLong() > lastSeq);
                lastSeq = message.path("seq").asLong();
                flows.add(message.path("flowName").asText());
                assertEquals("sent", message.path("result").asText());
            }
        }
        assertTrue(flows.contains("Temperatura") && flows.contains("Presion") && !flows.contains("Caudal"));
        JsonNode own = batches.stream().filter(b -> "own".equals(b.path("payload").path("flowId").asText()))
            .findFirst().orElseThrow().path("payload");
        assertEquals("Caudal", own.path("messages").get(0).path("flowName").asText());
        assertTrue(own.path("file").path("path").asText().contains("Caudal_"));
    }

    @Test
    public void openFileOpensTheFileTheCoreWrites() throws Exception {
        importPlant("json");
        List<Path> opened = new ArrayList<>();
        server.setFolderOpener(path -> opened.add(path));

        send("OPEN_OUTPUT_FILE", "before", "{\"outputId\":\"o1\"}");
        send("START_GROUP", "a", "{\"groupId\":\"g1\"}");
        send("OPEN_OUTPUT_FILE", "open", "{\"outputId\":\"o1\"}");
        send("OPEN_OUTPUT_FILE", "none", "{}");
        send("STOP_SYSTEM", "stop", "{}");

        assertEquals("NO_FILE", reply("ERROR", "before").path("payload").path("code").asText());
        assertEquals(1, opened.size());
        assertTrue(opened.get(0).getFileName().toString().startsWith("lecturas_"));
        assertEquals("INVALID_PAYLOAD", reply("ERROR", "none").path("payload").path("code").asText());
    }
}
