package com.gensynth.core.desktop.bridge;

import com.gensynth.core.desktop.DesktopFileChooser;
import com.gensynth.core.desktop.ExternalLinkOpener;
import com.gensynth.core.persistence.ProjectFileFormat;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.ws.*;
import org.java_websocket.WebSocket;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Handles messages sent from JavaScript (window.javaBridge) to Java.
 */
public class GensynthMessageRouter extends CefMessageRouterHandlerAdapter {
    private static final Logger logger = LoggerFactory.getLogger(GensynthMessageRouter.class);
    private static final javax.swing.filechooser.FileNameExtensionFilter PROJECT_FILE_FILTER =
            new javax.swing.filechooser.FileNameExtensionFilter(
                    "GenSynth project (*" + ProjectFileFormat.EXTENSION + ")", ProjectFileFormat.EXTENSION.substring(1));
    private static final javax.swing.filechooser.FileNameExtensionFilter RECORDING_FILE_FILTER =
            new javax.swing.filechooser.FileNameExtensionFilter(
                    "GenSynth recording (*" + RecordingFormat.EXTENSION + ")", RecordingFormat.EXTENSION.substring(1));
    /** Load accepts projects and recordings: a recording opens in replay mode. */
    private static final javax.swing.filechooser.FileNameExtensionFilter PROJECT_OR_RECORDING_FILTER =
            new javax.swing.filechooser.FileNameExtensionFilter(
                    "GenSynth project or recording (*" + ProjectFileFormat.EXTENSION + ", *" + RecordingFormat.EXTENSION + ")",
                    ProjectFileFormat.EXTENSION.substring(1), RecordingFormat.EXTENSION.substring(1));
    private static final String DEFAULT_PROJECT_FILE_NAME = "gen-synth-project" + ProjectFileFormat.EXTENSION;
    private static final String OPEN_EXTERNAL_URL = "OPEN_EXTERNAL_URL";
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    private final javax.swing.JFrame parentFrame;
    /** True while a save, load or folder dialog is open: only one may be open at a time. */
    private final java.util.concurrent.atomic.AtomicBoolean fileDialogOpen = new java.util.concurrent.atomic.AtomicBoolean(false);
    /** Virtual socket of this window, created with the first command and kept for the push messages. */
    private DesktopBridgeSocket desktopSocket;

    public GensynthMessageRouter(javax.swing.JFrame parentFrame) {
        this.parentFrame = parentFrame;
    }

    @Override
    public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId, String request, boolean persistent,
            CefQueryCallback callback) {
        logger.info("[BRIDGE] Command received from UI: {}", request);
        try {
            route(browser, request, callback);
        } catch (Exception e) {
            logger.error("[BRIDGE] Error processing command", e);
            callback.failure(500, e.getMessage());
        }
        // Every query is handled here: it is always answered through the callback
        return true;
    }

    /**
     * Answers a command of the UI: the desktop-only ones (external links and file dialogs) here,
     * the rest in the Core through the virtual socket of this window.
     */
    private void route(CefBrowser browser, String request, CefQueryCallback callback) {
        // Routed by the type of the command, never by its text: payloads now carry file paths,
        // and a folder named "SAVE_STATE" must not turn a load into a save
        com.fasterxml.jackson.databind.JsonNode command = parse(request);
        String type = command.path("type").asText("");

        // Desktop-only request answered here
        if (OPEN_EXTERNAL_URL.equals(type)) {
            String url = command.path("payload").path("url").asText(null);
            if (ExternalLinkOpener.open(url)) {
                callback.success("{\"status\":\"ok\"}");
            } else {
                callback.failure(403, "URL not allowed");
            }
            return;
        }

        UiBridgeWebSocketServer server = com.gensynth.core.App.getWsServer();
        if (server == null) {
            callback.failure(500, "Gen-Synth Core is not fully initialized");
            return;
        }

        switch (type) {
            case "SAVE_STATE" -> saveState(commandId(command), server, callback, browser);
            case "PICK_DIRECTORY" -> pickDirectory(commandId(command), server, callback);
            case "PICK_RECORDING_FILE" -> pickRecordingFile(command, server, callback);
            case "LOAD_STATE" -> loadState(command, server, callback, browser);
            case "OPEN_RECORDING" -> openRecording(command, request, server, callback, browser);
            // Route the command to the main server logic using the virtual socket
            default -> dispatch(server, request, callback, browser);
        }
    }

    /** Shows a save dialog in desktop mode and exports the project to the chosen file. */
    private void saveState(String commandId, UiBridgeWebSocketServer server, CefQueryCallback callback,
                           CefBrowser browser) {
        runFileDialog(commandId, callback, () -> {
            java.util.Optional<java.io.File> selected = DesktopFileChooser.saveFile(parentFrame,
                    "Save Gen-Synth Configuration", PROJECT_FILE_FILTER, new java.io.File(DEFAULT_PROJECT_FILE_NAME));

            if (selected.isPresent()) {
                String path = ProjectFileFormat.ensureExtension(selected.get().getAbsolutePath());
                // Construct the EXPORT_STATE command with mandatory protocolVersion and payload object
                String exportCommand = String.format(
                        "{\"type\":\"EXPORT_STATE\",\"commandId\":\"%s\",\"protocolVersion\":\"1.0.0\",\"payload\":{\"filePath\":\"%s\"}}",
                        commandId, path.replace("\\", "\\\\"));
                dispatch(server, exportCommand, callback, browser);
            } else {
                answerCancelled("SAVE_STATE", commandId, server, callback);
            }
        });
    }

    /** Shows a folder picker and sends the chosen folder to the UI. */
    private void pickDirectory(String commandId, UiBridgeWebSocketServer server, CefQueryCallback callback) {
        runFileDialog(commandId, callback, () -> {
            java.util.Optional<java.io.File> selected =
                    DesktopFileChooser.chooseDirectory(parentFrame, "Select Output Directory");

            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            if (selected.isPresent()) {
                payload.put("status", "success");
                payload.put("path", selected.get().getAbsolutePath());
                server.broadcastMessage("PICK_DIRECTORY_RESULT", commandId, payload);
                callback.success("{\"status\":\"success\"}");
            } else {
                payload.put("status", "cancelled");
                server.broadcastMessage("PICK_DIRECTORY_RESULT", commandId, payload);
                // Also send as a direct response to satisfy the bridge promise
                answerCancelled("PICK_DIRECTORY", commandId, server, callback);
            }
        });
    }

    /**
     * Shows a save dialog for the file of a recording (REC) and sends the chosen path to the UI
     * ({@code PICK_RECORDING_FILE_RESULT}); the UI then arms the recorder with UPDATE_RECORDING.
     */
    private void pickRecordingFile(com.fasterxml.jackson.databind.JsonNode command, UiBridgeWebSocketServer server,
                                   CefQueryCallback callback) {
        String commandId = commandId(command);
        String suggested = command.path("payload").path("suggestedPath").asText("");
        runFileDialog(commandId, callback, () -> {
            java.io.File initial = suggested.isBlank()
                ? new java.io.File("simulation" + RecordingFormat.EXTENSION) : new java.io.File(suggested);
            java.util.Optional<java.io.File> selected = DesktopFileChooser.saveFile(parentFrame,
                    "Record the simulation to", RECORDING_FILE_FILTER, initial);
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            if (selected.isPresent()) {
                payload.put("status", "success");
                payload.put("path", RecordingFormat.ensureExtension(selected.get().getAbsolutePath()));
                server.broadcastMessage("PICK_RECORDING_FILE_RESULT", commandId, payload);
                callback.success("{\"status\":\"success\"}");
            } else {
                payload.put("status", "cancelled");
                server.broadcastMessage("PICK_RECORDING_FILE_RESULT", commandId, payload);
                answerCancelled("PICK_RECORDING_FILE", commandId, server, callback);
            }
        });
    }

    /**
     * Shows an open dialog in desktop mode and loads the chosen project; with a file path (a
     * project sent by the command line or opened with a double click) that file is loaded directly.
     */
    private void loadState(com.fasterxml.jackson.databind.JsonNode command, UiBridgeWebSocketServer server,
                           CefQueryCallback callback, CefBrowser browser) {
        String commandId = commandId(command);
        String filePath = command.path("payload").path("filePath").asText("");
        if (!filePath.isBlank()) {
            runFileDialog(commandId, callback,
                    () -> loadFile(new java.io.File(filePath), commandId, server, callback, browser));
            return;
        }
        runFileDialog(commandId, callback, () -> {
            java.util.Optional<java.io.File> selected =
                    DesktopFileChooser.openFile(parentFrame, "Load Gen-Synth Project", PROJECT_OR_RECORDING_FILTER);
            if (selected.isPresent()) {
                loadFile(selected.get(), commandId, server, callback, browser);
            } else {
                answerCancelled("LOAD_STATE", commandId, server, callback);
            }
        });
    }

    /**
     * Loads a project, or opens a recording in replay mode when the file is a {@code .gsrec}
     * (chosen in Load, sent by the command line or opened with a double click).
     */
    private void loadFile(java.io.File file, String commandId, UiBridgeWebSocketServer server,
                          CefQueryCallback callback, CefBrowser browser) {
        if (RecordingFormat.hasExtension(file.getName())) {
            dispatch(server, openRecordingCommand(commandId, file.getAbsolutePath()), callback, browser);
        } else {
            loadProject(file, commandId, server, callback, browser);
        }
    }

    /**
     * Opens a recording in replay mode: without a file path, the user picks it in an open dialog.
     */
    private void openRecording(com.fasterxml.jackson.databind.JsonNode command, String request,
                               UiBridgeWebSocketServer server, CefQueryCallback callback, CefBrowser browser) {
        if (!command.path("payload").path("filePath").asText("").isBlank()) {
            dispatch(server, request, callback, browser);
            return;
        }
        String commandId = commandId(command);
        runFileDialog(commandId, callback, () -> {
            java.util.Optional<java.io.File> selected =
                    DesktopFileChooser.openFile(parentFrame, "Open a GenSynth recording", RECORDING_FILE_FILTER);
            if (selected.isPresent()) {
                dispatch(server, openRecordingCommand(commandId, selected.get().getAbsolutePath()), callback, browser);
            } else {
                answerCancelled("OPEN_RECORDING", commandId, server, callback);
            }
        });
    }

    /**
     * @param commandId the identifier of the command received from the UI, kept so its answer settles it
     * @param path      absolute path of the recording
     * @return the OPEN_RECORDING command for the Core
     */
    static String openRecordingCommand(String commandId, String path) {
        com.fasterxml.jackson.databind.node.ObjectNode command = JSON.createObjectNode();
        command.put("type", "OPEN_RECORDING");
        command.put("commandId", commandId);
        command.put("protocolVersion", "1.0.0");
        command.putObject("payload").put("filePath", path);
        return command.toString();
    }

    /**
     * Tells the UI that the user closed a file dialog without choosing anything, as a proper
     * CoreMessage on the desktop socket and as the answer of the query.
     */
    private static void answerCancelled(String type, String commandId, UiBridgeWebSocketServer server,
                                        CefQueryCallback callback) {
        String cancelResponse = String.format(
                "{\"type\":\"%s\",\"commandId\":\"%s\",\"protocolVersion\":\"1.0.0\",\"payload\":{\"status\":\"cancelled\"}}",
                type, commandId);
        WebSocket uiSocket = server.getDesktopSocket();
        if (uiSocket != null) {
            uiSocket.send(cancelResponse);
        }
        callback.success(cancelResponse);
    }

    /**
     * Loads a project file into the Core as IMPORT_STATE, with its path so the UI knows which
     * file is open (and Save writes back to it). Files that are not GenSynth projects are
     * rejected before the Core state is touched.
     */
    private void loadProject(java.io.File file, String commandId, UiBridgeWebSocketServer server,
                             CefQueryCallback callback, CefBrowser browser) {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode project =
                    ProjectFileFormat.read(file.toPath(), server.getObjectMapper());
            project.put("sourceFilePath", file.getAbsolutePath());
            String content = server.getObjectMapper().writeValueAsString(project);
            String fullImportCommand = String.format(
                    "{\"type\":\"IMPORT_STATE\",\"commandId\":\"%s\",\"protocolVersion\":\"1.0.0\",\"payload\":%s}",
                    commandId, content);
            dispatch(server, fullImportCommand, callback, browser);
        } catch (Exception e) {
            logger.error("[BRIDGE] Error loading file", e);
            // The UI only listens to the desktop socket, so report the error there too
            WebSocket uiSocket = server.getDesktopSocket();
            if (uiSocket != null) {
                String code = e instanceof IllegalArgumentException ? "INVALID_PROJECT_FILE" : "LOAD_FAILED";
                server.sendError(uiSocket, commandId, code, e.getMessage(), null);
            }
            callback.failure(500, "Error loading file: " + e.getMessage());
        }
    }

    /**
     * Sends a command to the Core through the virtual socket of this window, which answers the
     * given query and keeps pushing messages to the browser afterwards.
     *
     * @param server   the Core engine
     * @param command  the command to run
     * @param callback the query callback answered by the first message sent back
     * @param browser  the browser of this window
     */
    synchronized void dispatch(UiBridgeWebSocketServer server, String command, CefQueryCallback callback,
                               CefBrowser browser) {
        if (desktopSocket == null) {
            desktopSocket = new DesktopBridgeSocket(callback, browser);
        } else {
            desktopSocket.setCallback(callback);
        }
        server.handleDesktopCommand(command, desktopSocket);
    }

    /**
     * @param request the command received from the UI
     * @return the command as JSON, or an empty object when it is not valid JSON (the Core then
     *         answers it with its own error)
     */
    static com.fasterxml.jackson.databind.JsonNode parse(String request) {
        try {
            com.fasterxml.jackson.databind.JsonNode command = JSON.readTree(request);
            return command == null ? JSON.createObjectNode() : command;
        } catch (Exception e) {
            return JSON.createObjectNode();
        }
    }

    /**
     * Runs a file dialog request on the Swing thread, one at a time. A request that arrives while
     * a dialog is open (for example the same command sent again) is rejected instead of opening a
     * second dialog over the first one, which would save or load twice.
     *
     * @param commandId the identifier of the command received from the UI
     * @param callback  the query callback, failed with 409 when a dialog is already open
     * @param dialog   shows the dialog and answers the UI
     */
    void runFileDialog(String commandId, CefQueryCallback callback, Runnable dialog) {
        if (!fileDialogOpen.compareAndSet(false, true)) {
            logger.warn("[BRIDGE] Ignoring command {}: a file dialog is already open", commandId);
            callback.failure(409, "A file dialog is already open");
            return;
        }
        javax.swing.SwingUtilities.invokeLater(() -> {
            try {
                dialog.run();
            } finally {
                fileDialogOpen.set(false);
            }
        });
    }

    /**
     * @param command the command received from the UI
     * @return its identifier, or a made-up one when it has none
     */
    private static String commandId(com.fasterxml.jackson.databind.JsonNode command) {
        String commandId = command.path("commandId").asText("");
        return commandId.isEmpty() ? "unknown_" + System.currentTimeMillis() : commandId;
    }
}
