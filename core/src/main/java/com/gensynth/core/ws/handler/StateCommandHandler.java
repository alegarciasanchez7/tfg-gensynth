package com.gensynth.core.ws.handler;

import com.gensynth.core.config.AppPaths;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.model.GroupDefinition;
import com.gensynth.core.model.ProjectSettings;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.model.Variable;
import com.gensynth.core.persistence.ProjectFileFormat;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.util.UniqueNames;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static com.gensynth.core.ws.BridgeProtocol.SOURCE_SYSTEM;

/**
 * Handles state serialization and persistence commands (GET_INITIAL_STATE, LOAD_STATE, SAVE_STATE, IMPORT_STATE, EXPORT_STATE).
 */
public class StateCommandHandler implements CommandHandler {
    private static final String GROUPS = "groups";
    private static final String SETTINGS = "settings";
    private static final String OUTPUTS = "outputs";
    private static final String FILE_PATH = "filePath";

    private static final Logger logger = LoggerFactory.getLogger(StateCommandHandler.class);

    /**
     * How long a scheduled write waits (see {@link #schedulePersistState()}): the edits made in
     * the meantime are written with it, once.
     */
    public static final long PERSIST_DELAY_MILLIS = 400;

    private final BridgeContext ctx;
    /** Guards {@link #pendingPersist}; never held while waiting for the state lock. */
    private final Object persistLock = new Object();
    /** The scheduled write not run yet, or null. */
    private ScheduledFuture<?> pendingPersist;

    /**
     * Constructs a StateCommandHandler with the shared BridgeContext.
     *
     * @param ctx the shared bridge context
     */
    public StateCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Methods are routed individually by UiBridgeWebSocketServer.
    }

    /**
     * Handles the GET_INITIAL_STATE command.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     */
    public void handleGetInitialState(WebSocket conn, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        server.sendMessage(conn, "INITIAL_STATE", commandId, buildInitialStatePayload(commandId));
        server.systemCommandHandler.sendFlowsMetrics(conn);
        // A window opened with a project (--open, double click) loads it once its UI is ready
        if (conn != null && conn == server.getDesktopSocket()) {
            server.deliverPendingOpenProject(conn);
        }
    }

    /**
     * Handles the REQUEST_OPEN_PROJECT command, sent by the command line ({@code edit}) or by a
     * second launch of the application (double click on a project file): the desktop window
     * opens the project, or a new one, through the same steps as Load or New; a {@code .gsrec}
     * recording opens in replay mode.
     *
     * @param conn      the connection that asked
     * @param commandId the command identifier
     * @param payload   {@code { "filePath": "<absolute path>" }}; without it, a new project
     */
    public void handleRequestOpenProject(WebSocket conn, String commandId, JsonNode payload) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String filePath = payload == null ? null : payload.path(FILE_PATH).asText(null);
        if (filePath != null && filePath.isBlank()) {
            filePath = null;
        }
        if (filePath != null && RecordingFormat.hasExtension(filePath)) {
            // A recording opens in replay mode: the window reads it (it may be large), only check it exists
            if (!Files.isRegularFile(Path.of(filePath))) {
                server.sendError(conn, commandId, "LOAD_FAILED", "File not found: " + filePath, Map.of(FILE_PATH, filePath));
                return;
            }
        } else if (filePath != null) {
            try {
                // Checked here so the one asking learns at once that the file cannot be opened
                ProjectFileFormat.read(Path.of(filePath), ctx.getObjectMapper());
            } catch (IllegalArgumentException e) {
                server.sendError(conn, commandId, "INVALID_PROJECT_FILE", e.getMessage(), Map.of(FILE_PATH, filePath));
                return;
            } catch (IOException e) {
                server.sendError(conn, commandId, "LOAD_FAILED", "Cannot read " + filePath + ": " + e.getMessage(),
                    Map.of(FILE_PATH, filePath));
                return;
            }
        }
        if (!server.hasWindow()) {
            server.sendError(conn, commandId, "NO_DESKTOP_WINDOW",
                "GenSynth is running without its window (browser mode): open the project from the browser", Map.of());
            return;
        }
        server.requestOpenProject(filePath);
        server.sendAck(conn, commandId, "open_project_requested");
    }

    /**
     * Handles the LOAD_STATE command.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     */
    public void handleLoadState(WebSocket conn, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        loadRuntimeState(true);
        server.logToBackend("info", SOURCE_SYSTEM, "State loaded from repository", commandId);
        handleGetInitialState(conn, commandId);
    }

    /**
     * Handles the SAVE_STATE command.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     */
    public void handleSaveState(WebSocket conn, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        persistState();
        server.logToBackend("info", SOURCE_SYSTEM, "State saved to repository", commandId);
        server.sendAck(conn, commandId, "state_saved");
    }

    /**
     * Handles the IMPORT_STATE command.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     * @param payload the JSON payload containing the complete project state, optionally its
     *                {@code settings} (defaults when missing) and the {@code sourceFilePath}
     *                it was read from (echoed back in the ack)
     */
    public void handleImportState(WebSocket conn, String commandId, JsonNode payload) {
        UiBridgeWebSocketServer server = ctx.getServer();
        if (payload == null || !payload.has(GROUPS)) {
            server.sendError(conn, commandId, "INVALID_PAYLOAD", "IMPORT_STATE requires a payload with 'groups' array", Map.of());
            return;
        }

        try {
            int importedGroups = importProject(payload, true);

            // Echo the source file path (set by the desktop LOAD_STATE dialog) so the UI can track the open file
            String sourceFilePath = payload.path("sourceFilePath").asText(null);
            if (sourceFilePath != null && !sourceFilePath.isBlank()) {
                server.sendAck(conn, commandId, "state_imported", Map.of(FILE_PATH, sourceFilePath));
            } else {
                server.sendAck(conn, commandId, "state_imported");
            }
            server.logToBackend("info", SOURCE_SYSTEM, "State imported from UI (" + importedGroups + " groups)", commandId);
            server.broadcastGroupsUpdate();
            server.broadcastOutputsUpdate();
            server.broadcastSystemStatus();
            server.sendVariablesUpdate();
            server.settingsCommandHandler.broadcastSettingsUpdate();
            server.broadcastFlowsMetrics();

        } catch (Exception e) {
            logger.error("Failed to import state", e);
            server.sendError(conn, commandId, "INTERNAL_ERROR", "Failed to parse imported state: " + e.getMessage(), Map.of());
        }
    }

    /**
     * Replaces the runtime state with a complete project: stops every running group, then loads
     * the groups, variables and settings of the payload. Used by IMPORT_STATE and by the
     * headless command line, which does not persist the imported project.
     *
     * @param payload the project state ({@code groups}, {@code variables} and optional {@code settings})
     * @param persist true to save the imported state to the state repository (autosave)
     * @return the number of imported groups
     * @throws IllegalArgumentException if the payload has no {@code groups} or cannot be parsed
     */
    public int importProject(JsonNode payload, boolean persist) {
        if (payload == null || !payload.has(GROUPS)) {
            throw new IllegalArgumentException("The project requires a 'groups' array");
        }
        UiBridgeWebSocketServer server = ctx.getServer();
        ObjectMapper objectMapper = ctx.getObjectMapper();

        List<GroupDefinition> newGroups = readGroups(payload.path(GROUPS), objectMapper);
        List<Variable> newVariables = readVariables(payload.path("variables"), objectMapper);
        List<SharedOutput> newOutputs = readOutputs(payload.path(OUTPUTS), objectMapper);

        ProjectSettings settings = ProjectSettings.fromPayload(
            payload.has(SETTINGS) ? objectMapper.convertValue(payload.get(SETTINGS), Map.class) : null
        );

        synchronized (ctx.getStateLock()) {
            // Stop everything before clearing
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                server.flowCommandHandler.stopGroupInternal(group);
            }

            ctx.getGroupsById().clear();
            ctx.getVariablesById().clear();
            ctx.getConnectorByFlowId().clear();

            for (GroupDefinition def : newGroups) {
                ctx.getGroupsById().put(def.getGroupId(), GroupRuntime.fromDefinition(def));
            }
            for (Variable variable : newVariables) {
                ctx.getVariablesById().put(variable.getId(), variable);
            }
            ctx.getOutputsById().clear();
            for (SharedOutput output : newOutputs) {
                ctx.getOutputsById().put(output.getId(), output);
            }
            // Flows of projects saved before outputs existed get one of their own
            server.outputCommandHandler.giveOutputsToFlowsWithout();
            logDuplicateNames(ctx.getGroupsById().values());

            ctx.setSystemRunning(false);
            ctx.applyProjectSettings(settings);
            if (persist) {
                persistState();
            }
        }
        return newGroups.size();
    }

    /** @return the groups of an imported project ({@code groups} array; none when it is not an array) */
    private static List<GroupDefinition> readGroups(JsonNode groupsNode, ObjectMapper objectMapper) {
        List<GroupDefinition> groups = new ArrayList<>();
        if (groupsNode.isArray()) {
            for (JsonNode groupNode : groupsNode) {
                @SuppressWarnings("unchecked")
                Map<String, Object> groupMap = objectMapper.convertValue(groupNode, Map.class);
                groups.add(GroupDefinition.fromPayload(groupMap));
            }
        }
        return groups;
    }

    /**
     * @return the outputs of an imported project ({@code outputs} array; none when it is
     *         missing, as in projects saved before outputs existed). An output that cannot be
     *         read is skipped with a warning: its flows then report that it does not exist.
     */
    private static List<SharedOutput> readOutputs(JsonNode outputsNode, ObjectMapper objectMapper) {
        List<SharedOutput> outputs = new ArrayList<>();
        if (outputsNode.isArray()) {
            for (JsonNode outputNode : outputsNode) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> outputMap = objectMapper.convertValue(outputNode, Map.class);
                    outputs.add(SharedOutput.fromPayload(outputMap));
                } catch (IllegalArgumentException e) {
                    logger.warn("Skipping an output that cannot be read: {}", e.getMessage());
                }
            }
        }
        return outputs;
    }

    /** @return the variables of an imported project ({@code variables} array; none when it is not an array) */
    private static List<Variable> readVariables(JsonNode variablesNode, ObjectMapper objectMapper) {
        List<Variable> variables = new ArrayList<>();
        if (variablesNode.isArray()) {
            for (JsonNode varNode : variablesNode) {
                @SuppressWarnings("unchecked")
                Map<String, Object> varMap = objectMapper.convertValue(varNode, Map.class);
                Variable variable = Variable.fromPayload(varMap);
                if (variable.getScope().equals("LOCAL")) {
                    logger.info("Importing LOCAL variable '{}' for flow '{}'", variable.getName(), variable.getFlowId());
                }
                variables.add(variable);
            }
        }
        return variables;
    }

    /**
     * Handles the EXPORT_STATE command.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     * @param payload the JSON payload containing the filePath
     */
    public void handleExportState(WebSocket conn, String commandId, JsonNode payload) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String filePath = server.requireTextField(conn, commandId, payload, FILE_PATH, "INVALID_PAYLOAD", "EXPORT_STATE");
        if (filePath == null) return;

        try {
            List<GroupDefinition> groupDefinitions = new ArrayList<>();
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                groupDefinitions.add(group.toDefinition());
            }

            ctx.getStateRepository().exportState(
                java.nio.file.Paths.get(filePath),
                groupDefinitions,
                new ArrayList<>(ctx.getVariablesById().values()),
                new ArrayList<>(ctx.getOutputsById().values()),
                ctx.getProjectSettings()
            );

            server.sendAck(conn, commandId, "state_exported", Map.of(FILE_PATH, filePath));
            server.sendLog(conn, "info", SOURCE_SYSTEM, "State exported to: " + filePath);
        } catch (Exception e) {
            server.sendError(conn, commandId, "EXPORT_FAILED", "Could not save the project. " + e.getMessage(), Map.of("path", filePath));
        }
    }

    /**
     * Persists the current runtime state of groups, variables and project settings to the state
     * repository now. A scheduled write is no longer needed and is cancelled.
     */
    public void persistState() {
        cancelPendingPersist();
        writeState();
    }

    /**
     * Writes the state a little later (see {@link #PERSIST_DELAY_MILLIS}) instead of now, for
     * edits that come in a row, such as the fields of a variable: each one would otherwise write
     * the whole project to disk. A write already scheduled takes the new edits too, since it
     * reads the state when it runs.
     */
    public void schedulePersistState() {
        synchronized (persistLock) {
            if (pendingPersist != null) {
                return;
            }
            try {
                pendingPersist = ctx.getScheduler().schedule(
                        this::runScheduledPersist, PERSIST_DELAY_MILLIS, TimeUnit.MILLISECONDS);
                return;
            } catch (RejectedExecutionException e) {
                // Shutting down: nothing will run later, so write below
                logger.debug("Scheduler stopped, writing the state now");
            }
        }
        writeStateLocked();
    }

    /**
     * Writes now the state of a scheduled write that has not run yet, if any. Called before the
     * application stops and before the state is read back from the repository.
     */
    public void flushPendingState() {
        if (cancelPendingPersist()) {
            writeStateLocked();
        }
    }

    /** Writes the state while holding the state lock, so it is not changed halfway. */
    private void writeStateLocked() {
        synchronized (ctx.getStateLock()) {
            writeState();
        }
    }

    private void runScheduledPersist() {
        // Same lock order as the command handlers: the state lock first, then persistLock
        synchronized (ctx.getStateLock()) {
            synchronized (persistLock) {
                pendingPersist = null;
            }
            writeState();
        }
    }

    /**
     * @return whether a scheduled write was pending
     */
    private boolean cancelPendingPersist() {
        synchronized (persistLock) {
            if (pendingPersist == null) {
                return false;
            }
            pendingPersist.cancel(false);
            pendingPersist = null;
            return true;
        }
    }

    private void writeState() {
        try {
            List<GroupDefinition> groupDefinitions = new ArrayList<>();
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                groupDefinitions.add(group.toDefinition());
            }

            ctx.getStateRepository().saveGroups(groupDefinitions);
            ctx.getStateRepository().saveVariables(new ArrayList<>(ctx.getVariablesById().values()));
            ctx.getStateRepository().saveSettings(ctx.getProjectSettings());
            ctx.getStateRepository().saveOutputs(new ArrayList<>(ctx.getOutputsById().values()));
        } catch (Exception e) {
            ctx.getTotalErrors().incrementAndGet();
        }
    }

    /**
     * Loads the runtime state of groups, variables and project settings from the state repository.
     *
     * @param createDefaultIfEmpty if true and the repository is empty, saves an empty state to initialize
     */
    public void loadRuntimeState(boolean createDefaultIfEmpty) {
        UiBridgeWebSocketServer server = ctx.getServer();
        // The repository must have the last edits before it is read back
        flushPendingState();
        synchronized (ctx.getStateLock()) {
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                server.flowCommandHandler.stopGroupInternal(group);
            }

            ctx.getGroupsById().clear();
            ctx.getVariablesById().clear();
            ctx.getConnectorByFlowId().clear();

            try {
                List<GroupDefinition> persistedGroups = ctx.getStateRepository().loadGroups();
                List<Variable> persistedVariables = ctx.getStateRepository().loadVariables();
                ctx.getOutputsById().clear();
                for (SharedOutput output : ctx.getStateRepository().loadOutputs()) {
                    ctx.getOutputsById().put(output.getId(), output);
                }
                ctx.applyProjectSettings(ctx.getStateRepository().loadSettings());

                if (persistedGroups.isEmpty() && createDefaultIfEmpty) {
                    persistState();
                } else {
                    for (GroupDefinition definition : persistedGroups) {
                        ctx.getGroupsById().put(definition.getGroupId(), GroupRuntime.fromDefinition(definition));
                    }
                    // Flows saved before outputs existed get one of their own
                    if (server.outputCommandHandler.giveOutputsToFlowsWithout()) {
                        persistState();
                    }
                    logDuplicateNames(ctx.getGroupsById().values());
                }

                for (Variable variable : persistedVariables) {
                    ctx.getVariablesById().put(variable.getId(), variable);
                }

                ctx.setSystemRunning(false);
            } catch (Exception e) {
                ctx.setSystemRunning(false);
            }
        }
    }

    /**
     * Describes the repeated names of a loaded project: groups with the same name and flows with
     * the same name in one group (same name = equal after trimming, ignoring case). New names are
     * checked by the commands, but older projects may contain them; they are still loaded as they
     * are, since renaming would change their outputs.
     *
     * @param groups the loaded groups
     * @return one warning per repeated name, empty when every name is unique
     */
    public static List<String> duplicateNameWarnings(Collection<GroupRuntime> groups) {
        List<String> warnings = new ArrayList<>();
        List<String> groupNames = new ArrayList<>();
        for (GroupRuntime group : groups) {
            groupNames.add(group.name);
            for (String name : UniqueNames.duplicates(group.flowNames(null))) {
                warnings.add("Group '" + group.name + "' has several flows named '" + name
                    + "': with file output they write to the same file. Rename them.");
            }
        }
        for (String name : UniqueNames.duplicates(groupNames)) {
            warnings.add("Several groups are named '" + name
                + "': with file output their flows can write to the same files. Rename them.");
        }
        return warnings;
    }

    private static void logDuplicateNames(Collection<GroupRuntime> groups) {
        for (String warning : duplicateNameWarnings(groups)) {
            logger.warn("[SYSTEM] {}", warning);
        }
    }

    /**
     * Builds a complete payload representing the initial state of the simulator.
     *
     * @param commandId the command identifier
     * @return the initial state payload map
     */
    public Map<String, Object> buildInitialStatePayload(String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        Map<String, Object> payload = new LinkedHashMap<>();
        if (commandId != null) {
            payload.put("commandId", commandId);
        }

        payload.put("systemStatus", server.systemCommandHandler.buildSystemStatusPayload(null));
        payload.put(GROUPS, server.toGroupsPayload());

        List<Map<String, Object>> variablesPayload = new ArrayList<>();
        synchronized (ctx.getStateLock()) {
            for (Variable variable : ctx.getVariablesById().values()) {
                variablesPayload.add(VariableCommandHandler.normalizeVariablePayloadForUi(variable.toPayload()));
            }
        }
        payload.put("variables", variablesPayload);
        payload.put(OUTPUTS, server.toOutputsPayload());
        payload.put(SETTINGS, ctx.getProjectSettings().toPayload());
        payload.put("outputFolder", ctx.outputFolderPayload());
        payload.put("recording", ctx.getServer().recordingCommandHandler.statusPayload());
        // The recording open in replay mode, so a reloaded UI goes back to it; null in the editor
        payload.put("replay", ctx.getServer().replayCommandHandler.openedPayload());
        payload.put("replayStatus", ctx.getServer().replayCommandHandler.replayStatusPayload());
        payload.put("metrics", server.systemCommandHandler.buildMetricsPayload(null));
        payload.put("connectorCatalog", ctx.getConnectorCatalogService().listAvailableConnectors());

        try {
            Path reportPath = AppPaths.current().rollbackReport();
            if (java.nio.file.Files.exists(reportPath)) {
                String content = java.nio.file.Files.readString(reportPath, java.nio.charset.StandardCharsets.UTF_8);
                // Strip UTF-8 BOM if present
                if (content.startsWith("\uFEFF")) {
                    content = content.substring(1);
                }
                payload.put("rollbackReport", ctx.getObjectMapper().readTree(content));
                java.nio.file.Files.delete(reportPath);
                logger.info("[PLUGINS] Rollback report embedded in INITIAL_STATE and cleared.");
            }
        } catch (Exception e) {
            logger.error("Failed to include rollback report in initial state", e);
            try {
                java.nio.file.Files.deleteIfExists(AppPaths.current().rollbackReport());
            } catch (Exception ignored) {
                // Best effort: a report left behind is shown again on the next start
            }
        }

        return payload;
    }
}
