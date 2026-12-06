package com.gensynth.core.ws;

import com.gensynth.core.TestWaits;
import com.gensynth.core.connectors.plugin.PluginInstallerImpl;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.model.StartProblem;
import com.gensynth.core.persistence.JsonStateRepositoryImpl;
import com.gensynth.core.persistence.StateRepository;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.junit.Test;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import org.java_websocket.WebSocket;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.mockito.ArgumentCaptor;

public class UiBridgeWebSocketServerTest {

    @Test
    public void createFlowPersistsConnectorConfigFromPayload() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());

        // Pre-create the group needed for the flow via repository
        repository.saveGroups(List.of(new com.gensynth.core.model.GroupDefinition("g-rabbit", "Rabbit Group", "Test Description", 1, "parallel")));

        UiBridgeWebSocketServer server = new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                repository,
                new PluginInstallerImpl(tempDir));

        String command = """
                {
                  "id": "cmd-create-flow-1",
                  "type": "CREATE_FLOW",
                  "protocolVersion": "1.0.0",
                  "payload": {
                    "groupId": "g-rabbit",
                    "name": "File Flow Test",
                    "technology": "file",
                    "host": "localhost",
                    "port": 9999,
                    "topic": "test.file",
                    "interval": 1000,
                    "burst": 1,
                    "template": "{\\\"value\\\":{{n}}}",
                    "connectorConfig": {
                      "outputDir": "./outputs-e2e",
                      "format": "txt",
                      "fileName": "flow_test_output"
                    }
                  }
                }
                """;

        // 1. Send LOAD_STATE to populate memory from repository
        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"cmd-load\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");

        // 2. Send CREATE_FLOW command
        server.onMessage(null, command);

        Field groupsField = UiBridgeWebSocketServer.class.getDeclaredField("groupsById");
        groupsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> groups = (Map<String, Object>) groupsField.get(server);

        Object groupRuntime = groups.get("g-rabbit");
        assertNotNull(groupRuntime);

        Field flowsField = groupRuntime.getClass().getDeclaredField("flows");
        flowsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Object> flows = (List<Object>) flowsField.get(groupRuntime);

        Object created = flows.stream().filter(flow -> {
            try {
                Field nameField = flow.getClass().getDeclaredField("name");
                nameField.setAccessible(true);
                return "File Flow Test".equals(nameField.get(flow));
            } catch (Exception e) {
                return false;
            }
        }).findFirst().orElse(null);

        assertNotNull("Expected created flow in runtime state", created);

        // A flow created with connector settings gets an output of its own, named after it, with them
        Field outputField = created.getClass().getDeclaredField("outputId");
        outputField.setAccessible(true);
        com.gensynth.core.model.SharedOutput output = server.outputsById.get((String) outputField.get(created));
        assertNotNull("the flow must send to an output of its own", output);
        assertEquals("File Flow Test", output.getName());
        Map<String, Object> cfg = output.getConnectorConfig();

        assertEquals("./outputs-e2e", cfg.get("outputDir"));
        assertNull("the file format follows the flow's message format, it is not stored", cfg.get("format"));
        assertEquals("flow_test_output", cfg.get("fileName"));
    }

    @Test
    public void handleCommandCorrelatesCommandIdInResponse() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-initial-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        
        UiBridgeWebSocketServer server = new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                repository,
                new PluginInstallerImpl(tempDir));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        String commandId = "test-command-id-123";
        String command = "{\"type\":\"GET_INITIAL_STATE\",\"commandId\":\"" + commandId
                + "\",\"protocolVersion\":\"1.0.0\"}";

        server.onMessage(mockConn, command);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        // Should send TRACE_EVENT (START), INITIAL_STATE, TRACE_EVENT (END)
        verify(mockConn, atLeastOnce()).send(captor.capture());

        List<String> sentMessages = captor.getAllValues();
        boolean foundInitialStateWithCommandId = false;
        boolean foundStartTrace = false;
        boolean foundEndTrace = false;

        ObjectMapper mapper = new ObjectMapper();
        for (String msg : sentMessages) {
            JsonNode root = mapper.readTree(msg);
            String type = root.path("type").asText();
            if ("INITIAL_STATE".equals(type)) {
                if (commandId.equals(root.path("commandId").asText())) {
                    foundInitialStateWithCommandId = true;
                }
            } else if ("TRACE_EVENT".equals(type)) {
                JsonNode payload = root.path("payload");
                if (commandId.equals(payload.path("commandId").asText())) {
                    if ("START".equals(payload.path("type").asText()))
                        foundStartTrace = true;
                    if ("END".equals(payload.path("type").asText()))
                        foundEndTrace = true;
                }
            }
        }

        assertTrue("INITIAL_STATE should have correlated commandId", foundInitialStateWithCommandId);
        assertTrue("Should have sent START trace", foundStartTrace);
        assertTrue("Should have sent END trace", foundEndTrace);
    }

    @Test
    public void variableUpdateAndAutoRecoveryWorksCorrectly() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-var-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());

        UiBridgeWebSocketServer server = new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                repository,
                new PluginInstallerImpl(tempDir));

        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        // 1. CREATE_VARIABLE with config
        String createCmd = """
                {
                  "id": "cmd-create-var-1",
                  "type": "CREATE_VARIABLE",
                  "protocolVersion": "1.0.0",
                  "payload": {
                    "variableId": "var-numeric-1",
                    "name": "numeric_test",
                    "type": "numeric",
                    "scope": "global",
                    "config": {
                      "min": 5,
                      "max": 25,
                      "precision": "INTEGER"
                    }
                  }
                }
                """;
        server.onMessage(mockConn, createCmd);

        Field varsField = UiBridgeWebSocketServer.class.getDeclaredField("variablesById");
        varsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, com.gensynth.core.model.Variable> variables = (Map<String, com.gensynth.core.model.Variable>) varsField.get(server);

        com.gensynth.core.model.Variable createdVar = variables.get("var-numeric-1");
        assertNotNull(createdVar);
        assertEquals("numeric_test", createdVar.getName());
        assertEquals("numeric", createdVar.getType());
        assertEquals(5, ((Number) createdVar.getConfig().get("min")).intValue());
        assertEquals(25, ((Number) createdVar.getConfig().get("max")).intValue());

        // 2. UPDATE_VARIABLE with new config
        String updateCmd = """
                {
                  "id": "cmd-update-var-1",
                  "type": "UPDATE_VARIABLE",
                  "protocolVersion": "1.0.0",
                  "payload": {
                    "variableId": "var-numeric-1",
                    "name": "numeric_test_updated",
                    "type": "numeric",
                    "scope": "global",
                    "config": {
                      "min": 10,
                      "max": 50,
                      "precision": "INTEGER"
                    }
                  }
                }
                """;
        server.onMessage(mockConn, updateCmd);

        com.gensynth.core.model.Variable updatedVar = variables.get("var-numeric-1");
        assertNotNull(updatedVar);
        assertEquals("numeric_test_updated", updatedVar.getName());
        assertEquals(10, ((Number) updatedVar.getConfig().get("min")).intValue());
        assertEquals(50, ((Number) updatedVar.getConfig().get("max")).intValue());

        // 3. Test Auto-recovery of legacy payload (config is empty, but defaultValue is json string)
        java.util.Map<String, Object> legacyPayload = new java.util.HashMap<>();
        legacyPayload.put("id", "var-legacy-1");
        legacyPayload.put("name", "legacy_var");
        legacyPayload.put("type", "numeric");
        legacyPayload.put("scope", "GLOBAL");
        legacyPayload.put("defaultValue", "{\"min\":12,\"max\":99}");
        legacyPayload.put("config", java.util.Map.of());

        com.gensynth.core.model.Variable legacyVar = com.gensynth.core.model.Variable.fromPayload(legacyPayload);
        assertNotNull(legacyVar);
        assertNotNull(legacyVar.getConfig());
        assertEquals(12, ((Number) legacyVar.getConfig().get("min")).intValue());
        assertEquals(99, ((Number) legacyVar.getConfig().get("max")).intValue());
    }

    @Test
    public void importAndExportStateAcksIncludeFilePath() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-file-path-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        UiBridgeWebSocketServer server = new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                repository,
                new PluginInstallerImpl(tempDir));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        String importCommand = """
                {
                  "type": "IMPORT_STATE",
                  "commandId": "cmd-import",
                  "protocolVersion": "1.0.0",
                  "payload": { "groups": [], "variables": [], "sourceFilePath": "/tmp/project.gsynth" }
                }
                """;
        server.onMessage(mockConn, importCommand);

        Path exportPath = tempDir.resolve("exported.gsynth");
        String exportCommand = "{\"type\":\"EXPORT_STATE\",\"commandId\":\"cmd-export\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"filePath\":\"" + exportPath.toString().replace("\\", "\\\\") + "\"}}";
        server.onMessage(mockConn, exportCommand);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(mockConn, atLeastOnce()).send(captor.capture());

        ObjectMapper mapper = new ObjectMapper();
        JsonNode importAck = null;
        JsonNode exportAck = null;
        for (String msg : captor.getAllValues()) {
            JsonNode root = mapper.readTree(msg);
            if (!"CONNECTION_STATUS".equals(root.path("type").asText())) continue;
            if ("cmd-import".equals(root.path("commandId").asText())) importAck = root.path("payload");
            if ("cmd-export".equals(root.path("commandId").asText())) exportAck = root.path("payload");
        }

        assertNotNull("IMPORT_STATE should be acknowledged", importAck);
        assertEquals("state_imported", importAck.path("result").asText());
        assertEquals("/tmp/project.gsynth", importAck.path("filePath").asText());

        assertNotNull("EXPORT_STATE should be acknowledged", exportAck);
        assertEquals("state_exported", exportAck.path("result").asText());
        assertEquals(exportPath.toString(), exportAck.path("filePath").asText());
        assertTrue("Exported file should exist", Files.exists(exportPath));

        // The exported file must be a valid GenSynth project that can be loaded back
        JsonNode exported = com.gensynth.core.persistence.ProjectFileFormat.read(exportPath, mapper);
        assertEquals(com.gensynth.core.persistence.ProjectFileFormat.FORMAT_ID, exported.path("format").asText());
        assertEquals(com.gensynth.core.persistence.ProjectFileFormat.VERSION, exported.path("version").asText());
    }

    // ============ Tick settings ============

    private static UiBridgeWebSocketServer newServer(Path tempDir, StateRepository repository) {
        return new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                repository,
                new PluginInstallerImpl(tempDir));
    }

    private static List<JsonNode> sentMessages(WebSocket conn) throws Exception {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(conn, atLeastOnce()).send(captor.capture());
        ObjectMapper mapper = new ObjectMapper();
        List<JsonNode> messages = new java.util.ArrayList<>();
        for (String msg : captor.getAllValues()) {
            messages.add(mapper.readTree(msg));
        }
        return messages;
    }

    private static JsonNode findMessage(List<JsonNode> messages, String type, String commandId) {
        for (JsonNode message : messages) {
            if (type.equals(message.path("type").asText())
                    && (commandId == null || commandId.equals(message.path("commandId").asText()))) {
                return message;
            }
        }
        return null;
    }

    @Test
    public void updateSettingsAppliesPersistsAndBroadcasts() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-settings-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, """
                {
                  "type": "UPDATE_SETTINGS",
                  "commandId": "cmd-settings",
                  "protocolVersion": "1.0.0",
                  "payload": { "tick": { "mode": "FIXED_RATE", "value": 250, "unit": "MILLISECONDS" } }
                }
                """);

        com.gensynth.core.model.TickSettings expected = new com.gensynth.core.model.TickSettings(
                com.gensynth.core.model.TickSettings.Mode.FIXED_RATE, 250, com.gensynth.core.model.TickSettings.Unit.MILLISECONDS);
        assertEquals(expected, server.tickClock.getSettings());
        assertEquals(expected, repository.loadSettings().tick());

        // Desktop socket is null and the mock is not a registered connection, so only the ack reaches it
        List<JsonNode> messages = sentMessages(mockConn);
        JsonNode ack = findMessage(messages, "CONNECTION_STATUS", "cmd-settings");
        assertNotNull("UPDATE_SETTINGS should be acknowledged", ack);
        assertEquals("settings_updated", ack.path("payload").path("result").asText());
        assertEquals(250, ack.path("payload").path("settings").path("tick").path("value").asInt());
        server.shutdown();
    }

    @Test
    public void updateSettingsRejectsInvalidTick() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-settings-invalid-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, "{\"type\":\"UPDATE_SETTINGS\",\"commandId\":\"cmd-bad\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"tick\":{\"mode\":\"FIXED_RATE\",\"value\":0,\"unit\":\"SECONDS\"}}}");
        server.onMessage(mockConn, "{\"type\":\"UPDATE_SETTINGS\",\"commandId\":\"cmd-missing\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");

        List<JsonNode> messages = sentMessages(mockConn);
        JsonNode badError = findMessage(messages, "ERROR", "cmd-bad");
        assertNotNull(badError);
        assertEquals("INVALID_PAYLOAD", badError.path("payload").path("code").asText());
        assertNotNull(findMessage(messages, "ERROR", "cmd-missing"));
        assertEquals(com.gensynth.core.model.TickSettings.defaults(), server.tickClock.getSettings());
        server.shutdown();
    }

    @Test
    public void initialStateAndMetricsIncludeTickInformation() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-initial-settings-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, "{\"type\":\"GET_INITIAL_STATE\",\"commandId\":\"cmd-init\",\"protocolVersion\":\"1.0.0\"}");

        JsonNode initial = findMessage(sentMessages(mockConn), "INITIAL_STATE", "cmd-init");
        assertNotNull(initial);
        JsonNode tick = initial.path("payload").path("settings").path("tick");
        assertEquals("FIXED_RATE", tick.path("mode").asText());
        assertEquals(1, tick.path("value").asInt());
        assertEquals("SECONDS", tick.path("unit").asText());
        assertTrue(initial.path("payload").path("metrics").has("ticksPerSecond"));
        assertTrue(initial.path("payload").path("metrics").has("totalTicks"));
        server.shutdown();
    }

    @Test
    public void importStateAppliesSettingsAndExportWritesThem() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-import-settings-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, """
                {
                  "type": "IMPORT_STATE",
                  "commandId": "cmd-import-settings",
                  "protocolVersion": "1.0.0",
                  "payload": {
                    "groups": [], "variables": [],
                    "settings": { "tick": { "mode": "AS_FAST_AS_POSSIBLE", "value": 2, "unit": "MINUTES" } }
                  }
                }
                """);
        assertEquals(com.gensynth.core.model.TickSettings.Mode.AS_FAST_AS_POSSIBLE, server.tickClock.getSettings().mode());
        assertEquals(2, server.tickClock.getSettings().value());

        Path exportPath = tempDir.resolve("with-settings.gsynth");
        server.onMessage(mockConn, "{\"type\":\"EXPORT_STATE\",\"commandId\":\"cmd-export-settings\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"filePath\":\"" + exportPath.toString().replace("\\", "\\\\") + "\"}}");
        JsonNode exported = com.gensynth.core.persistence.ProjectFileFormat.read(exportPath, new ObjectMapper());
        assertEquals(com.gensynth.core.persistence.ProjectFileFormat.VERSION, exported.path("version").asText());
        assertEquals("AS_FAST_AS_POSSIBLE", exported.path("settings").path("tick").path("mode").asText());

        // An old 1.0.0 project without settings falls back to the defaults
        server.onMessage(mockConn, "{\"type\":\"IMPORT_STATE\",\"commandId\":\"cmd-import-old\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groups\":[],\"variables\":[]}}");
        assertEquals(com.gensynth.core.model.TickSettings.defaults(), server.tickClock.getSettings());
        server.shutdown();
    }

    @Test
    public void loadStateRestoresPersistedSettings() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-load-settings-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        repository.saveSettings(new com.gensynth.core.model.ProjectSettings(new com.gensynth.core.model.TickSettings(
                com.gensynth.core.model.TickSettings.Mode.FIXED_RATE, 5, com.gensynth.core.model.TickSettings.Unit.SECONDS)));
        UiBridgeWebSocketServer server = newServer(tempDir, repository);

        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"cmd-load\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");

        assertEquals(5, server.tickClock.getSettings().value());
        assertEquals(com.gensynth.core.model.TickSettings.Unit.SECONDS, server.tickClock.getSettings().unit());
        server.shutdown();
    }

    // ============ Output folder ============

    private static String outputFolderCommand(String commandId, Path folder) {
        String path = folder == null ? "null" : "\"" + folder.toString().replace("\\", "\\\\") + "\"";
        return "{\"type\":\"UPDATE_OUTPUT_FOLDER\",\"commandId\":\"" + commandId + "\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"path\":" + path + "}}";
    }

    @Test
    public void updateOutputFolderIsSavedReportedAndUsedByTheNextStart() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-output-folder-");
        Path chosen = tempDir.resolve("My results");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, outputFolderCommand("cmd-folder", chosen));

        JsonNode ack = findMessage(sentMessages(mockConn), "CONNECTION_STATUS", "cmd-folder");
        assertNotNull("UPDATE_OUTPUT_FOLDER should be acknowledged", ack);
        assertEquals("output_folder_updated", ack.path("payload").path("result").asText());
        JsonNode folder = ack.path("payload").path("outputFolder");
        assertEquals(chosen.toAbsolutePath().toString(), folder.path("path").asText());
        assertTrue(folder.path("custom").asBoolean());
        assertTrue("A missing folder is created", Files.isDirectory(chosen));

        // A new server on the same state folder (an app restart) keeps the choice
        server.shutdown();
        server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        server.onMessage(mockConn, "{\"type\":\"GET_INITIAL_STATE\",\"commandId\":\"cmd-init-folder\",\"protocolVersion\":\"1.0.0\"}");
        JsonNode initial = findMessage(sentMessages(mockConn), "INITIAL_STATE", "cmd-init-folder");
        assertNotNull(initial);
        assertEquals(chosen.toAbsolutePath().toString(), initial.path("payload").path("outputFolder").path("path").asText());

        server.onMessage(null, "{\"type\":\"START_SYSTEM\",\"commandId\":\"cmd-start-folder\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        Path sessionDir = Path.of(server.bridgeContext.getCurrentOutputDir());
        server.onMessage(null, "{\"type\":\"STOP_SYSTEM\",\"commandId\":\"cmd-stop-folder\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        assertEquals(chosen.toAbsolutePath(), sessionDir.getParent());
        assertTrue(sessionDir.getFileName().toString().startsWith("OUTPUT_FILES_"));
        server.shutdown();
    }

    @Test
    public void systemStatusReportsTheSessionFolderAndKeepsItAfterStop() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-session-status-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        server.onMessage(null, outputFolderCommand("cmd-folder-status", tempDir.resolve("results")));
        assertNull(server.systemCommandHandler.buildSystemStatusPayload(null).get("sessionOutputDir"));

        server.onMessage(null, "{\"type\":\"START_SYSTEM\",\"commandId\":\"cmd-start-status\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        String sessionDir = server.bridgeContext.getCurrentOutputDir();
        assertNotNull(sessionDir);
        assertEquals(sessionDir, server.systemCommandHandler.buildSystemStatusPayload(null).get("sessionOutputDir"));

        server.onMessage(null, "{\"type\":\"STOP_SYSTEM\",\"commandId\":\"cmd-stop-status\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        assertEquals("The folder is still shown after STOP, when the files are looked for",
            sessionDir, server.systemCommandHandler.buildSystemStatusPayload(null).get("sessionOutputDir"));
        server.shutdown();
    }

    @Test
    public void openOutputFolderShowsTheSessionFolderOrElseTheOutputFolder() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-open-folder-");
        Path chosen = tempDir.resolve("results");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        List<Path> opened = new java.util.ArrayList<>();
        server.setFolderOpener(folder -> opened.add(folder));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);
        String open = "{\"type\":\"OPEN_OUTPUT_FOLDER\",\"commandId\":\"%s\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}";

        server.onMessage(mockConn, outputFolderCommand("cmd-folder-open", chosen));
        server.onMessage(null, "{\"type\":\"START_SYSTEM\",\"commandId\":\"cmd-start-open\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        Path sessionDir = Path.of(server.bridgeContext.getCurrentOutputDir()).toAbsolutePath();

        // No connector wrote a file yet, so the session folder does not exist: the output folder is shown
        server.onMessage(mockConn, String.format(open, "cmd-open-base"));
        assertEquals(List.of(chosen.toAbsolutePath()), opened);
        JsonNode ack = findMessage(sentMessages(mockConn), "CONNECTION_STATUS", "cmd-open-base");
        assertNotNull("OPEN_OUTPUT_FOLDER should be acknowledged", ack);
        assertEquals("output_folder_opened", ack.path("payload").path("result").asText());
        assertEquals(chosen.toAbsolutePath().toString(), ack.path("payload").path("path").asText());

        Files.createDirectories(sessionDir);
        server.onMessage(mockConn, String.format(open, "cmd-open-session"));
        assertEquals(sessionDir, opened.get(1));

        server.setFolderOpener(folder -> false);
        server.onMessage(mockConn, String.format(open, "cmd-open-headless"));
        JsonNode error = findMessage(sentMessages(mockConn), "ERROR", "cmd-open-headless");
        assertNotNull("A system without a desktop reports an error", error);
        assertEquals("UNSUPPORTED_OPERATION", error.path("payload").path("code").asText());
        assertTrue(error.path("payload").path("message").asText().contains(sessionDir.toString()));
        server.onMessage(null, "{\"type\":\"STOP_SYSTEM\",\"commandId\":\"cmd-stop-open\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        server.shutdown();
    }

    @Test
    public void updateOutputFolderRejectsRelativePathsAndNullRestoresTheDefault() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-output-folder-reset-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, outputFolderCommand("cmd-relative", Path.of("relative", "folder")));
        server.onMessage(mockConn, outputFolderCommand("cmd-set", tempDir.resolve("results")));
        server.onMessage(mockConn, outputFolderCommand("cmd-reset", null));

        List<JsonNode> messages = sentMessages(mockConn);
        JsonNode error = findMessage(messages, "ERROR", "cmd-relative");
        assertNotNull(error);
        assertEquals("INVALID_PAYLOAD", error.path("payload").path("code").asText());
        JsonNode reset = findMessage(messages, "CONNECTION_STATUS", "cmd-reset").path("payload").path("outputFolder");
        assertFalse(reset.path("custom").asBoolean());
        assertEquals(reset.path("defaultPath").asText(), reset.path("path").asText());
        assertTrue(server.devicePreferences.outputFolder().isEmpty());
        server.shutdown();
    }

    @Test
    public void tickClockRunsOnlyWhileSystemIsRunning() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-clock-lifecycle-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        assertFalse(server.tickClock.isRunning());

        server.onMessage(null, "{\"type\":\"START_SYSTEM\",\"commandId\":\"cmd-start\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        assertTrue(server.tickClock.isRunning());

        server.onMessage(null, "{\"type\":\"STOP_SYSTEM\",\"commandId\":\"cmd-stop\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        assertFalse(server.tickClock.isRunning());
        server.shutdown();
    }

    /**
     * Runs a real group with one file flow at a 20 ms tick until {@code minMessages} are sent.
     *
     * @return { sent messages, ticks }
     */
    private static long[] runEndToEnd(String outputMode, int everyTicks, long minMessages) throws Exception {
        return runEndToEnd(outputMode, "flow", everyTicks, minMessages);
    }

    private static long[] runEndToEnd(String outputMode, String sequentialOrder, int everyTicks, long minMessages) throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-e2e-ticks-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        com.gensynth.core.model.GroupDefinition definition =
                new com.gensynth.core.model.GroupDefinition("g-e2e", "E2E", "", 1, outputMode);
        definition.setSequentialOrder(sequentialOrder);
        repository.saveGroups(List.of(definition));
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        String outputDir = tempDir.resolve("out").toString().replace("\\", "\\\\");

        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"c1\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        server.onMessage(null, "{\"type\":\"CREATE_FLOW\",\"commandId\":\"c2\",\"protocolVersion\":\"1.0.0\",\"payload\":{"
                + "\"groupId\":\"g-e2e\",\"flowId\":\"f-e2e\",\"name\":\"E2E\",\"technology\":\"file\",\"host\":\"localhost\","
                + "\"everyTicks\":" + everyTicks + ",\"template\":\"{\\\"n\\\":{{n}}}\",\"connectorConfig\":{\"outputDir\":\"" + outputDir + "\"}}}");
        server.onMessage(null, "{\"type\":\"UPDATE_SETTINGS\",\"commandId\":\"c3\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"tick\":{\"mode\":\"FIXED_RATE\",\"value\":20,\"unit\":\"MILLISECONDS\"}}}");

        server.onMessage(null, "{\"type\":\"START_SYSTEM\",\"commandId\":\"c4\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        TestWaits.eventually().until(() -> server.totalMessages.get() >= minMessages);
        server.onMessage(null, "{\"type\":\"STOP_SYSTEM\",\"commandId\":\"c5\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");

        long[] result = { server.totalMessages.get(), server.tickClock.getTickCount() };
        assertFalse(server.tickClock.isRunning());
        server.shutdown();
        return result;
    }

    @Test
    public void tickClockDrivesRealMessageGenerationEndToEnd() throws Exception {
        long[] result = runEndToEnd("parallel", 1, 10);
        assertTrue("expected messages driven by the tick clock, got " + result[0], result[0] >= 10);
        assertTrue("at most one message per tick", result[0] <= result[1]);
    }

    @Test
    public void sequentialFlowSendsEveryNTicksEndToEnd() throws Exception {
        long[] result = runEndToEnd("sequential", 2, 5);
        assertTrue("expected messages, got " + result[0], result[0] >= 5);
        assertTrue("one message every 2 ticks: " + result[0] + " messages in " + result[1] + " ticks",
                result[0] <= result[1] / 2 + 1);
    }

    @Test
    public void sequentialGeneratedOrderSendsEndToEnd() throws Exception {
        long[] result = runEndToEnd("sequential", "generated", 1, 10);
        assertTrue("expected messages, got " + result[0], result[0] >= 10);
        assertTrue("at most one message per tick", result[0] <= result[1]);
    }

    @Test
    public void eventLossIsCreatedExportedAndReportedInFlowsMetrics() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-event-loss-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        repository.saveGroups(List.of(new com.gensynth.core.model.GroupDefinition("g-loss", "Loss", "", 1, "parallel")));
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);
        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"c1\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        server.onMessage(null, "{\"type\":\"CREATE_FLOW\",\"commandId\":\"c2\",\"protocolVersion\":\"1.0.0\",\"payload\":{"
                + "\"groupId\":\"g-loss\",\"flowId\":\"f-loss\",\"name\":\"Loss\",\"technology\":\"file\","
                + "\"lossPercent\":12.5,\"outageEveryTicks\":10,\"outageDurationTicks\":2}}");

        server.onMessage(mockConn, "{\"type\":\"GET_INITIAL_STATE\",\"commandId\":\"c3\",\"protocolVersion\":\"1.0.0\"}");
        JsonNode metrics = findMessage(sentMessages(mockConn), "FLOWS_METRICS", null);
        assertNotNull(metrics);
        JsonNode entry = metrics.path("payload").path("flows").get(0);
        assertEquals("f-loss", entry.path("flowId").asText());
        assertTrue("FLOWS_METRICS reports dropped", entry.has("dropped"));
        assertEquals(0, entry.path("dropped").asLong());

        Path exportPath = tempDir.resolve("event-loss.gsynth");
        server.onMessage(mockConn, "{\"type\":\"EXPORT_STATE\",\"commandId\":\"c4\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"filePath\":\"" + exportPath.toString().replace("\\", "\\\\") + "\"}}");
        JsonNode exportedFlow = com.gensynth.core.persistence.ProjectFileFormat.read(exportPath, new ObjectMapper())
                .path("groups").get(0).path("flows").get(0);
        assertEquals(12.5, exportedFlow.path("lossPercent").asDouble(), 0.0);
        assertEquals(10, exportedFlow.path("outageEveryTicks").asInt());
        assertEquals(2, exportedFlow.path("outageDurationTicks").asInt());
        server.shutdown();
    }

    @Test
    public void groupConfigRejectsUnknownOutputMode() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-output-mode-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        repository.saveGroups(List.of(new com.gensynth.core.model.GroupDefinition("g-mode", "Mode", "", 1, "parallel")));
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);
        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"c1\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");

        server.onMessage(mockConn, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"bad\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-mode\",\"outputMode\":\"round-robin\"}}");
        server.onMessage(mockConn, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"ok\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-mode\",\"outputMode\":\"sequential\"}}");

        List<JsonNode> messages = sentMessages(mockConn);
        JsonNode error = findMessage(messages, "ERROR", "bad");
        assertNotNull(error);
        assertEquals("INVALID_PAYLOAD", error.path("payload").path("code").asText());
        assertEquals("sequential", server.groupsById.get("g-mode").outputMode);
        server.shutdown();
    }

    // ============ Headless engine (command line) ============

    @Test
    public void importProjectWithoutPersistLeavesTheRepositoryUntouched() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-import-no-persist-");
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        JsonNode project = new ObjectMapper().readTree(
                "{\"groups\":[{\"id\":\"g-cli\",\"name\":\"CLI\",\"flows\":[]}],\"variables\":[]}");

        assertEquals(1, server.stateCommandHandler.importProject(project, false));

        assertTrue(server.groupsById.containsKey("g-cli"));
        assertTrue("nothing must be autosaved", repository.loadGroups().isEmpty());
        JsonNode withoutGroups = new ObjectMapper().readTree("{}");
        assertThrows(IllegalArgumentException.class,
                () -> server.stateCommandHandler.importProject(withoutGroups, false));
        server.shutdown();
    }

    @Test
    public void headlessEngineRunsWithoutOpeningAPort() throws Exception {
        UiBridgeWebSocketServer server = UiBridgeWebSocketServer.createHeadless(
                new ConnectorCatalogService(), new com.gensynth.core.persistence.NoOpStateRepository());

        String outputDir = Files.createTempDirectory("gensynth-ws-test-headless-").toString();
        server.systemCommandHandler.startSystemInternal(() -> outputDir);
        server.startBackgroundTasks();
        assertTrue(server.tickClock.isRunning());
        assertTrue(server.getConnectorErrors().isEmpty());

        server.systemCommandHandler.stopSystemInternal();
        assertFalse(server.tickClock.isRunning());
        // Shutting down a server that never started must not fail
        server.shutdown();
    }

    private static String flow(String id, String technology, boolean enabled, String template, String config) {
        return "{\"id\":\"" + id + "\",\"name\":\"F" + id + "\",\"technology\":\"" + technology + "\",\"enabled\":"
            + enabled + ",\"template\":\"" + template + "\",\"connectorConfig\":" + config + "}";
    }

    private static String group(String id, String name, String... flows) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"flows\":[" + String.join(",", flows) + "]}";
    }

    private static String variable(String id, String scope, String flowId, String type, String config) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + "\",\"scope\":\"" + scope + "\",\"flowId\":"
            + (flowId == null ? "null" : "\"" + flowId + "\"") + ",\"type\":\"" + type + "\",\"config\":" + config + "}";
    }

    private static UiBridgeWebSocketServer serverWithProject(String groups, String variables) throws Exception {
        UiBridgeWebSocketServer server = UiBridgeWebSocketServer.createHeadless(
                new ConnectorCatalogService(), new com.gensynth.core.persistence.NoOpStateRepository());
        server.stateCommandHandler.importProject(new ObjectMapper().readTree(
                "{\"groups\":[" + groups + "],\"variables\":[" + variables + "]}"), false);
        return server;
    }

    @Test
    public void checkProjectFindsEveryKindOfProblemWithoutStartingAnything() throws Exception {
        String txt = "{\"format\":\"txt\"}";
        UiBridgeWebSocketServer server = serverWithProject(String.join(",",
                group("g1", "Cycle", flow("1", "file", true, "{{a}}", txt)),
                group("g2", "Broken", flow("2", "file", true, "{{c}}", txt)),
                group("g3", "Items", flow("3", "file", true, "{{colors.item1}}", txt)),
                group("g4", "Invalid", flow("4", "file", true, "{{t}}", txt)),
                group("g5", "Connectors",
                        flow("5", "nope", true, "x", "{}"),
                        flow("6", "rabbitmq", true, "x", "{\"port\":\"abc\"}"),
                        flow("7", "nope", false, "x", "{}"))),
                String.join(",",
                variable("a", "local", "1", "numeric", "{\"pattern\":\"FORMULA\",\"formula\":\"{{b}} + 1\"}"),
                variable("b", "local", "1", "numeric", "{\"pattern\":\"FORMULA\",\"formula\":\"{{a}} + 1\"}"),
                variable("c", "local", "2", "numeric", "{\"pattern\":\"FORMULA\",\"formula\":\"{{nobody}} + 1\"}"),
                variable("colors", "local", "3", "list",
                        "{\"selectionStrategy\":\"RANDOM\",\"items\":[{\"id\":\"i1\",\"value\":\"red\",\"weight\":1.0}]}"),
                variable("t", "local", "4", "numeric", "{\"pattern\":\"RANDOM\",\"min\":10,\"max\":1}")));
        try {
            List<StartProblem> problems = server.systemCommandHandler.checkProject();

            assertEquals(List.of(StartProblem.Kind.CYCLE, StartProblem.Kind.BROKEN_REFERENCE,
                    StartProblem.Kind.INVALID_ITEM_REFERENCE, StartProblem.Kind.INVALID_VARIABLE,
                    StartProblem.Kind.CONNECTOR_NOT_INSTALLED, StartProblem.Kind.INVALID_CONNECTOR_CONFIG),
                    problems.stream().map(StartProblem::kind).toList());
            assertEquals(List.of("Cycle", "Broken", "Items", "Invalid", "Connectors", "Connectors"),
                    problems.stream().map(StartProblem::group).toList());
            assertTrue(problems.get(0).cycle().containsAll(List.of("a", "b")));
            assertTrue(problems.get(1).message(), problems.get(1).message().contains("nobody"));
            assertTrue(problems.get(3).message(), problems.get(3).message().contains("'t'"));
            assertEquals("F5", problems.get(4).flow());
            assertTrue(problems.get(5).message(), problems.get(5).message().startsWith("Invalid RabbitMQ settings of output 'F6': "));
            // The disabled flow with the same missing connector is not reported
            assertTrue(problems.stream().noneMatch(p -> "F7".equals(p.flow())));
            assertFalse("nothing is started", server.tickClock.isRunning());
            assertEquals(4, problems.stream().filter(StartProblem::blocking).count());
        } finally {
            server.shutdown();
        }
    }

    @Test
    public void sharedVariablesCannotStartWhenTheyReadLocalVariables() throws Exception {
        String txt = "{\"format\":\"txt\"}";
        String formula = "{\"pattern\":\"FORMULA\",\"formula\":\"{{%s}} + 1\"}";
        UiBridgeWebSocketServer server = serverWithProject(String.join(",",
                group("g1", "ReadsLocal", flow("1", "file", true, "{{shared}}", txt)),
                group("g2", "ReadsGlobal", flow("2", "file", true, "{{ok}}", txt))),
                String.join(",",
                variable("temp", "local", "1", "numeric", "{\"pattern\":\"RANDOM\",\"min\":1,\"max\":5}"),
                "{\"id\":\"shared\",\"name\":\"shared\",\"scope\":\"group\",\"groupId\":\"g1\",\"type\":\"numeric\","
                    + "\"config\":" + String.format(formula, "temp") + "}",
                variable("base", "global", null, "numeric", "{\"pattern\":\"RANDOM\",\"min\":1,\"max\":5}"),
                "{\"id\":\"ok\",\"name\":\"ok\",\"scope\":\"group\",\"groupId\":\"g2\",\"type\":\"numeric\","
                    + "\"config\":" + String.format(formula, "base") + "}"));
        try {
            List<StartProblem> problems = server.systemCommandHandler.checkProject();

            assertEquals(1, problems.size());
            assertEquals("ReadsLocal", problems.get(0).group());
            assertTrue(problems.get(0).blocking());
            assertTrue(problems.get(0).message(),
                    problems.get(0).message().startsWith("GROUP variable 'shared' depends on 'temp'"));
        } finally {
            server.shutdown();
        }
    }

    @Test
    public void checkProjectReportsAProblemOfAGlobalVariableOnce() throws Exception {
        String txt = "{\"format\":\"txt\"}";
        UiBridgeWebSocketServer server = serverWithProject(String.join(",",
                group("g1", "One", flow("1", "file", true, "{{shared}}", txt)),
                group("g2", "Two", flow("2", "file", true, "{{shared}}", txt))),
                variable("shared", "global", null, "numeric", "{\"pattern\":\"RANDOM\",\"min\":10,\"max\":1}"));
        try {
            List<StartProblem> problems = server.systemCommandHandler.checkProject();

            assertEquals(1, problems.size());
            assertEquals(StartProblem.Kind.INVALID_VARIABLE, problems.get(0).kind());
            assertNull("it belongs to no group in particular", problems.get(0).group());
        } finally {
            server.shutdown();
        }
    }

    @Test
    public void connectorErrorsNameTheConnector() throws Exception {
        // The output folder is a file, so File Output cannot create its folder
        String blocked = Files.createTempFile("gensynth-ws-test-not-a-folder-", ".txt").toString().replace("\\", "\\\\");
        UiBridgeWebSocketServer server = serverWithProject(
                group("g1", "Sensors", flow("1", "file", true, "x", "{\"outputDir\":\"" + blocked + "\"}")), "");
        try {
            String outputDir = Files.createTempDirectory("gensynth-ws-test-connector-").toString();
            server.systemCommandHandler.startSystemInternal(() -> outputDir);

            List<StartProblem> errors = server.getConnectorErrors();
            assertEquals(1, errors.size());
            assertEquals(StartProblem.Kind.CONNECTOR_FAILED, errors.get(0).kind());
            assertEquals("F1", errors.get(0).flow());
            assertTrue(errors.get(0).message(), errors.get(0).message().startsWith("File Output 1.0.0: "));
        } finally {
            server.systemCommandHandler.stopSystemInternal();
            server.shutdown();
        }
    }

    @Test
    public void aWindowOpenedWithAProjectLoadsItOnceItsUiIsReady() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-open-at-start-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        server.setWindowActivator(() -> { });
        server.setPendingOpenProject("/projects/plant.gsynth");
        WebSocket window = mock(WebSocket.class);
        when(window.isOpen()).thenReturn(true);
        server.desktopSocket.set(window);
        WebSocket browser = mock(WebSocket.class);
        when(browser.isOpen()).thenReturn(true);
        String getInitialState = "{\"type\":\"GET_INITIAL_STATE\",\"commandId\":\"%s\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}";

        // Another client asking first does not take it
        server.onMessage(browser, String.format(getInitialState, "b1"));
        verify(window, never()).send(anyString());

        server.onMessage(window, String.format(getInitialState, "w1"));
        server.onMessage(window, String.format(getInitialState, "w2"));

        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(window, atLeastOnce()).send(sent.capture());
        List<String> requests = sent.getAllValues().stream().filter(m -> m.contains("OPEN_PROJECT_REQUESTED")).toList();
        assertEquals("only once", 1, requests.size());
        assertTrue(requests.get(0), requests.get(0).contains("plant.gsynth"));
        // Right after the window's first INITIAL_STATE
        int initialState = indexOf(sent.getAllValues(), "\"type\":\"INITIAL_STATE\"");
        assertTrue(initialState >= 0 && sent.getAllValues().indexOf(requests.get(0)) > initialState);
        assertNull(server.takePendingOpenProject());
        server.shutdown();
    }

    private static int indexOf(List<String> messages, String text) {
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).contains(text)) {
                return i;
            }
        }
        return -1;
    }

    // ============ Sequential order and flow order ============

    private static UiBridgeWebSocketServer serverWithThreeFlows(Path tempDir) throws Exception {
        StateRepository repository = new JsonStateRepositoryImpl(tempDir.toString());
        repository.saveGroups(List.of(new com.gensynth.core.model.GroupDefinition("g-ord", "Ordered", "", 1, "sequential")));
        UiBridgeWebSocketServer server = newServer(tempDir, repository);
        server.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"c1\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        for (String id : List.of("a", "b", "c")) {
            server.onMessage(null, "{\"type\":\"CREATE_FLOW\",\"commandId\":\"cf-" + id + "\",\"protocolVersion\":\"1.0.0\","
                    + "\"payload\":{\"groupId\":\"g-ord\",\"flowId\":\"" + id + "\",\"name\":\"Flow " + id + "\",\"technology\":\"file\"}}");
        }
        return server;
    }

    private static List<String> flowIds(UiBridgeWebSocketServer server, String groupId) {
        return server.groupsById.get(groupId).flows.stream().map(flow -> flow.id).toList();
    }

    @Test
    public void groupConfigReordersFlowsAndSetsTheSequentialOrder() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-flow-order-");
        UiBridgeWebSocketServer server = serverWithThreeFlows(tempDir);

        server.onMessage(null, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"u1\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-ord\",\"sequentialOrder\":\"random\",\"flowIds\":[\"c\",\"a\",\"b\"]}}");

        assertEquals(List.of("c", "a", "b"), flowIds(server, "g-ord"));
        assertEquals("random", server.groupsById.get("g-ord").sequentialOrder);
        server.shutdown();

        // Both are saved: a new server on the same state folder loads them back
        UiBridgeWebSocketServer reloaded = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        reloaded.onMessage(null, "{\"type\":\"LOAD_STATE\",\"commandId\":\"c2\",\"protocolVersion\":\"1.0.0\",\"payload\":{}}");
        assertEquals(List.of("c", "a", "b"), flowIds(reloaded, "g-ord"));
        assertEquals("random", reloaded.groupsById.get("g-ord").sequentialOrder);
        reloaded.shutdown();
    }

    @Test
    public void invalidGroupConfigChangesNothing() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-flow-order-invalid-");
        UiBridgeWebSocketServer server = serverWithThreeFlows(tempDir);
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"bad-order\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-ord\",\"name\":\"Renamed\",\"sequentialOrder\":\"fifo\",\"flowIds\":[\"c\"]}}");
        server.onMessage(mockConn, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"bad-ids\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-ord\",\"name\":\"Renamed\",\"flowIds\":\"c,a,b\"}}");
        server.onMessage(mockConn, "{\"type\":\"UPDATE_GROUP_CONFIG\",\"commandId\":\"bad-mode\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-ord\",\"name\":\"Renamed\",\"outputMode\":\"round-robin\"}}");

        List<JsonNode> messages = sentMessages(mockConn);
        for (String commandId : List.of("bad-order", "bad-ids", "bad-mode")) {
            JsonNode error = findMessage(messages, "ERROR", commandId);
            assertNotNull(commandId + " should be rejected", error);
            assertEquals("INVALID_PAYLOAD", error.path("payload").path("code").asText());
        }
        GroupRuntime group = server.groupsById.get("g-ord");
        assertEquals("A rejected update must not rename the group", "Ordered", group.name);
        assertEquals("flow", group.sequentialOrder);
        assertEquals(List.of("a", "b", "c"), flowIds(server, "g-ord"));
        server.shutdown();
    }

    @Test
    public void createAndCloneKeepTheSequentialOrder() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-create-order-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));
        WebSocket mockConn = mock(WebSocket.class);
        when(mockConn.isOpen()).thenReturn(true);

        server.onMessage(mockConn, "{\"type\":\"CREATE_GROUP\",\"commandId\":\"bad\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"name\":\"Bad\",\"outputMode\":\"sequential\",\"sequentialOrder\":\"fifo\"}}");
        server.onMessage(null, "{\"type\":\"CREATE_GROUP\",\"commandId\":\"c1\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-gen\",\"name\":\"Gen\",\"outputMode\":\"sequential\",\"sequentialOrder\":\"generated\"}}");
        server.onMessage(null, "{\"type\":\"CLONE_GROUP\",\"commandId\":\"c2\",\"protocolVersion\":\"1.0.0\","
                + "\"payload\":{\"groupId\":\"g-gen\",\"count\":1}}");

        assertNotNull(findMessage(sentMessages(mockConn), "ERROR", "bad"));
        assertEquals(2, server.groupsById.size());
        for (GroupRuntime group : server.groupsById.values()) {
            assertEquals("generated", group.sequentialOrder);
        }
        server.shutdown();
    }

    @Test
    public void metricsReportTheHeapInUseReservedAndMaximum() throws Exception {
        Path tempDir = Files.createTempDirectory("gensynth-ws-test-metrics-");
        UiBridgeWebSocketServer server = newServer(tempDir, new JsonStateRepositoryImpl(tempDir.toString()));

        Map<String, Object> payload = server.systemCommandHandler.buildMetricsPayload(null);

        int memory = (Integer) payload.get("memory");
        int heap = (Integer) payload.get("heap");
        int maxHeap = (Integer) payload.get("maxHeap");
        assertEquals(Runtime.getRuntime().maxMemory() / (1024 * 1024), maxHeap);
        assertTrue("in use <= reserved", memory <= heap);
        assertTrue("reserved <= maximum", heap <= maxHeap);
        server.shutdown();
    }
}
