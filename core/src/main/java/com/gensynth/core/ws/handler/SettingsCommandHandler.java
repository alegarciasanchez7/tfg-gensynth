package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.config.FolderAccess;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.ProjectSettings;
import com.gensynth.core.model.TickSettings;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import org.java_websocket.WebSocket;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;

/**
 * Handles project settings commands (UPDATE_SETTINGS), which broadcast SETTINGS_UPDATE, and the
 * preferences of this computer (UPDATE_OUTPUT_FOLDER, OPEN_OUTPUT_FOLDER).
 */
public class SettingsCommandHandler implements CommandHandler {
    private static final String FIELD = "field";
    private static final String SOURCE_SETTINGS = "SETTINGS";
    private static final String PATH = "path";

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final BridgeContext ctx;

    /**
     * Constructs a SettingsCommandHandler with the shared BridgeContext.
     *
     * @param ctx the shared bridge context
     */
    public SettingsCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Methods are routed individually by UiBridgeWebSocketServer.
    }

    /**
     * Handles the UPDATE_SETTINGS command. The new tick and groups mode (at least one of them) are
     * validated, applied live (running groups keep running, the clock is rescheduled and the groups
     * mode applies from the next tick) and persisted. Nothing changes when one of them is invalid.
     *
     * @param conn the WebSocket connection
     * @param payload the JSON payload, e.g. {@code { "tick": { "mode", "value", "unit" }, "groupsMode": "sequential" }}
     * @param commandId the command identifier
     */
    public void handleUpdateSettings(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        JsonNode tickNode = payload == null ? null : payload.get("tick");
        JsonNode groupsModeNode = payload == null ? null : payload.get(ProjectSettings.GROUPS_MODE);
        if (!isValidSettingsPayload(conn, commandId, tickNode, groupsModeNode)) {
            return;
        }

        TickSettings tick = null;
        if (tickNode != null) {
            try {
                tick = TickSettings.fromPayload(ctx.getObjectMapper().convertValue(tickNode, MAP_TYPE));
            } catch (IllegalArgumentException e) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, e.getMessage(), Map.of(FIELD, "tick"));
                return;
            }
        }
        OutputMode groupsMode = groupsModeNode == null ? null : OutputMode.fromValue(groupsModeNode.asText());

        ProjectSettings settings;
        synchronized (ctx.getStateLock()) {
            settings = ctx.getProjectSettings();
            if (tick != null) {
                settings = settings.withTick(tick);
            }
            if (groupsMode != null) {
                settings = settings.withGroupsMode(groupsMode);
            }
            apply(settings);
        }
        server.sendAck(conn, commandId, "settings_updated", Map.of("settings", settings.toPayload()));
        broadcastSettingsUpdate();
        if (tick != null) {
            server.logToBackend("info", SOURCE_SETTINGS, "Tick clock set to " + tick.describe(), commandId);
        }
        if (groupsMode != null) {
            server.logToBackend("info", SOURCE_SETTINGS, "Groups run in " + groupsMode.wireValue() + " mode", commandId);
        }
    }

    /**
     * Checks the shape of an UPDATE_SETTINGS payload, sending the error when it is wrong.
     *
     * @return {@code true} when it sets a tick object, a valid groups mode or both
     */
    private boolean isValidSettingsPayload(WebSocket conn, String commandId, JsonNode tickNode, JsonNode groupsModeNode) {
        UiBridgeWebSocketServer server = ctx.getServer();
        if (tickNode == null && groupsModeNode == null) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "UPDATE_SETTINGS requires a 'tick' object or a 'groupsMode'",
                Map.of(FIELD, "tick"));
            return false;
        }
        if (tickNode != null && !tickNode.isObject()) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "UPDATE_SETTINGS requires a 'tick' object", Map.of(FIELD, "tick"));
            return false;
        }
        if (groupsModeNode != null && (!groupsModeNode.isTextual() || !OutputMode.isValid(groupsModeNode.asText()))) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "groupsMode must be 'parallel' or 'sequential'",
                Map.of(FIELD, ProjectSettings.GROUPS_MODE));
            return false;
        }
        return true;
    }

    /**
     * Applies new tick settings live: running groups keep running and the clock is rescheduled.
     * The settings are persisted with the project state. Used by the {@code tick} command of the
     * command line.
     *
     * @param tick the new tick settings (already validated by {@link TickSettings})
     * @return the project settings now in use
     */
    public ProjectSettings applyTick(TickSettings tick) {
        synchronized (ctx.getStateLock()) {
            ProjectSettings settings = ctx.getProjectSettings().withTick(tick);
            apply(settings);
            return settings;
        }
    }

    /** Applies and persists the settings; the caller holds the state lock. */
    private void apply(ProjectSettings settings) {
        ctx.applyProjectSettings(settings);
        ctx.getServer().persistState();
    }

    /**
     * Handles the UPDATE_OUTPUT_FOLDER command: changes the folder where each START creates its
     * session folder. The folder must be absolute; it is created when missing and must be
     * writable. A null or empty path goes back to the default folder. Running groups keep their
     * current session folder; the change applies from the next START.
     *
     * @param conn the WebSocket connection
     * @param payload the JSON payload, e.g. {@code { "path": "/home/ana/results" }}
     * @param commandId the command identifier
     */
    public void handleUpdateOutputFolder(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        JsonNode pathNode = payload == null ? null : payload.get(PATH);
        String rawPath = pathNode == null || pathNode.isNull() ? "" : pathNode.asText("").trim();

        Path folder = null;
        if (!rawPath.isEmpty()) {
            try {
                folder = Paths.get(rawPath);
            } catch (InvalidPathException e) {
                sendInvalidFolder(conn, commandId, "Invalid output folder: " + rawPath);
                return;
            }
            if (!folder.isAbsolute()) {
                sendInvalidFolder(conn, commandId, "The output folder must be a full path, e.g. one chosen with Browse: " + rawPath);
                return;
            }
            try {
                Files.createDirectories(folder);
            } catch (IOException | SecurityException e) {
                sendInvalidFolder(conn, commandId, FolderAccess.noPermissionMessage(folder));
                return;
            }
            if (!FolderAccess.canWriteIn(folder)) {
                sendInvalidFolder(conn, commandId, FolderAccess.noPermissionMessage(folder));
                return;
            }
        }

        try {
            ctx.getDevicePreferences().setOutputFolder(folder);
        } catch (IOException e) {
            server.sendError(conn, commandId, "INTERNAL_ERROR", "Could not save the output folder: " + e.getMessage(), Map.of(FIELD, PATH));
            return;
        }

        Map<String, Object> outputFolder = ctx.outputFolderPayload();
        server.sendAck(conn, commandId, "output_folder_updated", Map.of("outputFolder", outputFolder));
        server.logToBackend("info", SOURCE_SETTINGS, "Output folder set to " + outputFolder.get(PATH), commandId);
    }

    /**
     * Handles the OPEN_OUTPUT_FOLDER command: shows the folder of the current session in the file
     * explorer, or the output folder when the session folder does not exist yet. The folder is
     * always chosen here, never sent by the UI, so the UI cannot open arbitrary paths.
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     */
    public void handleOpenOutputFolder(WebSocket conn, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        Path folder = ctx.folderToOpen();
        try {
            Files.createDirectories(folder);
        } catch (IOException | SecurityException e) {
            server.sendError(conn, commandId, "INTERNAL_ERROR", "Could not create the folder " + folder + ": " + e.getMessage(),
                Map.of(PATH, folder.toString()));
            return;
        }
        if (!ctx.getFolderOpener().open(folder)) {
            server.sendError(conn, commandId, "UNSUPPORTED_OPERATION",
                "This computer cannot open folders (no graphical desktop). The folder is " + folder, Map.of(PATH, folder.toString()));
            return;
        }
        server.sendAck(conn, commandId, "output_folder_opened", Map.of(PATH, folder.toString()));
    }

    private void sendInvalidFolder(WebSocket conn, String commandId, String message) {
        ctx.getServer().sendError(conn, commandId, INVALID_PAYLOAD, message, Map.of(FIELD, PATH));
    }

    /**
     * Broadcasts the current project settings to every connected client.
     */
    public void broadcastSettingsUpdate() {
        ctx.getServer().broadcastMessage("SETTINGS_UPDATE", ctx.getProjectSettings().toPayload());
    }
}
