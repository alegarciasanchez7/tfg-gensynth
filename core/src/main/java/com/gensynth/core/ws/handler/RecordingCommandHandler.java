package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.api.IRecorder;
import com.gensynth.core.config.AppPaths;
import com.gensynth.core.config.FolderAccess;
import com.gensynth.core.flow.FlowFormats;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.model.Variable;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.recording.RecordingSettings;
import com.gensynth.core.recording.RecordingStatus;
import com.gensynth.core.recording.RecordingSummary;
import com.gensynth.core.util.Versions;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import com.gensynth.plugin.api.ConnectorField;
import com.gensynth.plugin.api.FieldType;
import org.java_websocket.WebSocket;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;

/**
 * Recording of simulations: UPDATE_RECORDING (arm or disarm REC before START),
 * OPEN_RECORDING_FOLDER, and the start and end of each recording when the simulation starts and
 * stops ({@code RECORDING_STATUS}, {@code RECORDING_SAVED}).
 */
public class RecordingCommandHandler implements CommandHandler {

    /** Folder of the recordings inside the output folder, when the user picks none. */
    public static final String RECORDINGS_FOLDER = "recordings";

    private static final String SOURCE = "RECORDING";
    private static final String FIELD = "field";
    private static final String PATH = "path";

    private final BridgeContext ctx;
    private volatile String projectName;
    private volatile RecordingSummary lastSaved;

    /**
     * @param ctx the shared bridge context
     */
    public RecordingCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Methods are routed individually by UiBridgeWebSocketServer.
    }

    /**
     * Handles UPDATE_RECORDING: {@code { enabled, path, results, projectName? }}. Arming needs an
     * absolute {@code .gsrec} path in a writable folder and at least one result; both are refused
     * while the simulation runs (a recording covers a whole run).
     *
     * @param conn      the connection
     * @param payload   the payload
     * @param commandId the command identifier
     */
    public void handleUpdateRecording(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        if (payload == null || !payload.isObject()) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "UPDATE_RECORDING requires a JSON object payload", null);
            return;
        }
        if (ctx.isSystemRunning()) {
            server.sendError(conn, commandId, "SIMULATION_RUNNING",
                "A recording covers a whole run: stop the simulation before changing REC", Map.of());
            return;
        }
        IRecorder recorder = ctx.getRecorder();
        if (!payload.path("enabled").asBoolean(false)) {
            recorder.disarm();
            server.sendAck(conn, commandId, "recording_updated", Map.of("recording", statusPayload()));
            broadcastStatus();
            return;
        }
        RecordingSettings settings;
        try {
            settings = new RecordingSettings(recordingFile(payload.path(PATH).asText("")), results(payload.path("results")));
        } catch (IllegalArgumentException ex) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, ex.getMessage(), Map.of(FIELD, PATH));
            return;
        }
        String name = payload.path("projectName").asText("");
        projectName = name.isBlank() ? null : name;
        recorder.arm(settings);
        server.sendAck(conn, commandId, "recording_updated", Map.of("recording", statusPayload()));
        broadcastStatus();
    }

    /**
     * Handles OPEN_RECORDING_FOLDER: {@code { path }} of an existing {@code .gsrec} file; shows its
     * folder in the file explorer. Only recordings are accepted, so the UI cannot open any path.
     *
     * @param conn      the connection
     * @param payload   the payload
     * @param commandId the command identifier
     */
    public void handleOpenRecordingFolder(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String raw = payload == null ? "" : payload.path(PATH).asText("");
        Path file;
        try {
            file = raw.isBlank() ? null : Path.of(raw).toAbsolutePath();
        } catch (InvalidPathException ex) {
            file = null;
        }
        if (file == null || !RecordingFormat.hasExtension(file.toString()) || !Files.isRegularFile(file)) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "Not a recording: " + raw, Map.of(FIELD, PATH));
            return;
        }
        Path folder = file.getParent();
        if (folder == null || !ctx.getFolderOpener().open(folder)) {
            server.sendError(conn, commandId, "UNSUPPORTED_OPERATION",
                "This computer cannot open folders (no graphical desktop). The folder is " + folder, Map.of(PATH, folder.toString()));
            return;
        }
        server.sendAck(conn, commandId, "recording_folder_opened", Map.of(PATH, folder.toString()));
    }

    /**
     * Arms the recorder from the command line ({@code start --record}).
     *
     * @param file    the file to write
     * @param results the results to keep
     * @param name    the project name for the header
     */
    public void armFromCli(Path file, Set<RecordedResult> results, String name) {
        projectName = name;
        ctx.getRecorder().arm(new RecordingSettings(file, results));
    }

    /**
     * Opens the file of a new recording when REC is armed. Called when the simulation goes from
     * stopped to running, before the clock starts. A file that cannot be created is reported and
     * the simulation runs without recording.
     */
    public void onSimulationStarted() {
        IRecorder recorder = ctx.getRecorder();
        if (recorder.settings().isEmpty()) {
            return;
        }
        UiBridgeWebSocketServer server = ctx.getServer();
        try {
            recorder.start(header());
            server.sendLogToAll("info", SOURCE, "Recording to " + recorder.status().path());
        } catch (IOException | RuntimeException ex) {
            server.sendLogToAll("error", SOURCE, "The recording could not start, the simulation runs without it: " + ex.getMessage());
        }
        broadcastStatus();
    }

    /**
     * Closes the recording being written, if any. Called when the simulation goes from running to
     * stopped, after the clock stops.
     */
    public void onSimulationStopped() {
        IRecorder recorder = ctx.getRecorder();
        if (!recorder.isRecording()) {
            return;
        }
        UiBridgeWebSocketServer server = ctx.getServer();
        try {
            Optional<RecordingSummary> summary = recorder.stop();
            summary.ifPresent(s -> {
                lastSaved = s;
                server.sendLogToAll("info", SOURCE, "Recording saved: " + s.file() + " (" + s.messages() + " messages)");
                server.broadcastMessage("RECORDING_SAVED", savedPayload(s, ctx.getSystemStartedAt()));
            });
        } catch (IOException ex) {
            server.sendLogToAll("error", SOURCE, "The recording stopped with an error: " + ex.getMessage());
        }
        broadcastStatus();
    }

    /**
     * Called when a write fails while recording (from the writer thread).
     *
     * @param error the error
     */
    public void onWriteFailed(IOException error) {
        ctx.getServer().sendLogToAll("error", SOURCE, "The recording stopped, the simulation goes on: " + error.getMessage());
        broadcastStatus();
    }

    /**
     * The file being written, or else the last one saved (command line snapshots).
     *
     * @return its path and messages; a null path when nothing was recorded
     */
    public RecordingStatus currentRecording() {
        RecordingStatus status = ctx.getRecorder().status();
        if ("recording".equals(status.state())) {
            return status;
        }
        RecordingSummary saved = lastSaved;
        return saved == null
            ? new RecordingStatus(status.state(), null, status.results(), 0, 0, status.error())
            : new RecordingStatus("saved", saved.file().toString(), status.results(), saved.messages(), saved.bytes(), status.error());
    }

    /**
     * Sends RECORDING_STATUS while a recording runs (once per second, from the background tasks).
     */
    public void emitStatusTick() {
        if (ctx.getRecorder().isRecording()) {
            broadcastStatus();
        }
    }

    /**
     * Broadcasts RECORDING_STATUS.
     */
    public void broadcastStatus() {
        ctx.getServer().broadcastMessage("RECORDING_STATUS", statusPayload());
    }

    /**
     * @return the payload of RECORDING_STATUS, with the default folder of new recordings
     */
    public Map<String, Object> statusPayload() {
        Map<String, Object> payload = new LinkedHashMap<>(ctx.getRecorder().status().toPayload());
        payload.put("defaultFolder", defaultFolder().toString());
        return payload;
    }

    /**
     * @return where new recordings go when the user does not pick a folder: {@code recordings}
     *         inside the output folder
     */
    public Path defaultFolder() {
        Path base = ctx.getDevicePreferences().outputFolder().orElse(AppPaths.current().outputsHome());
        return base.resolve(RECORDINGS_FOLDER).toAbsolutePath();
    }

    /**
     * @param name the project name, or null
     * @return the proposed file of a new recording, in the default folder and with the date
     */
    public Path defaultFile(String name) {
        return defaultFolder().resolve(RecordingFormat.defaultFileName(name, LocalDateTime.now()));
    }

    static Map<String, Object> savedPayload(RecordingSummary summary, long startedAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(PATH, summary.file().toString());
        payload.put("messages", summary.messages());
        payload.put("sent", summary.sent());
        payload.put("failed", summary.failed());
        payload.put("dropped", summary.dropped());
        payload.put("durationMs", startedAt > 0 ? Math.max(0, System.currentTimeMillis() - startedAt) : 0);
        payload.put("bytes", summary.bytes());
        return payload;
    }

    private static Path recordingFile(String raw) {
        Path file;
        try {
            file = raw.isBlank() ? null : Path.of(RecordingFormat.ensureExtension(raw.strip()));
        } catch (InvalidPathException ex) {
            throw new IllegalArgumentException("Invalid recording file: " + raw);
        }
        if (file == null) {
            throw new IllegalArgumentException("Choose the file of the recording");
        }
        if (!file.isAbsolute()) {
            throw new IllegalArgumentException("The recording file must be a full path, e.g. one chosen with Browse: " + raw);
        }
        Path folder = file.getParent();
        try {
            Files.createDirectories(folder);
        } catch (IOException | SecurityException ex) {
            throw new IllegalArgumentException(FolderAccess.noPermissionMessage(folder));
        }
        if (!FolderAccess.canWriteIn(folder)) {
            throw new IllegalArgumentException(FolderAccess.noPermissionMessage(folder));
        }
        return file;
    }

    private static Set<RecordedResult> results(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return EnumSet.of(RecordedResult.SENT, RecordedResult.FAILED);
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("'results' must be a list of sent, failed and dropped");
        }
        Set<RecordedResult> results = EnumSet.noneOf(RecordedResult.class);
        node.forEach(item -> results.add(RecordedResult.fromWire(item.asText())));
        return results;
    }

    /** Header of a new recording: what the replay needs to show and resend it. */
    private ObjectNode header() {
        ObjectNode header = ctx.getObjectMapper().createObjectNode();
        header.put("gensynth", Optional.ofNullable(Versions.current()).orElse("dev"));
        header.put("project", projectName);
        header.set("settings", ctx.getObjectMapper().valueToTree(ctx.getProjectSettings().toPayload()));
        synchronized (ctx.getStateLock()) {
            ArrayNode groups = header.putArray("groups");
            ArrayNode flows = header.putArray("flows");
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                groups.addObject().put("id", group.id).put("name", group.name);
                for (FlowRuntime flow : group.flows) {
                    flows.addObject().put("id", flow.id).put("name", flow.name).put("groupId", group.id)
                        .put("outputId", flow.outputId).put("format", flow.format)
                        .put("fileFormat", FlowFormats.fileFormat(flow.format, flow.template));
                }
            }
            ArrayNode outputs = header.putArray("outputs");
            for (SharedOutput output : ctx.getOutputsById().values()) {
                outputs.add(outputWithoutSecrets(output));
            }
            ArrayNode variables = header.putArray("variables");
            for (Variable variable : ctx.getVariablesById().values()) {
                variables.addObject().put("id", variable.getId()).put("name", variable.getName())
                    .put("type", variable.getType()).put("scope", variable.getScope())
                    .put("flowId", variable.getFlowId()).put("groupId", variable.getGroupId());
            }
        }
        return header;
    }

    /**
     * @param output an output of the project
     * @return the output as written in the header: password fields set to null and listed in {@code secretFields}
     */
    ObjectNode outputWithoutSecrets(SharedOutput output) {
        List<String> secrets = secretFields(output.getTechnology());
        Map<String, Object> config = new LinkedHashMap<>(output.getConnectorConfig() == null ? Map.of() : output.getConnectorConfig());
        secrets.forEach(key -> config.put(key, null));
        ObjectNode node = ctx.getObjectMapper().createObjectNode();
        node.put("id", output.getId()).put("name", output.getName()).put("technology", output.getTechnology());
        node.set("connectorConfig", ctx.getObjectMapper().valueToTree(config));
        ArrayNode list = node.putArray("secretFields");
        secrets.forEach(list::add);
        return node;
    }

    /**
     * @param technology a connector id
     * @return the keys of its password fields (empty when the connector is not installed)
     */
    public List<String> secretFields(String technology) {
        return ctx.getConnectorCatalogService().findLatestConnector(technology)
            .map(d -> d.fieldDefinitions().stream().filter(f -> f.getType() == FieldType.PASSWORD)
                .map(ConnectorField::getKey).toList())
            .orElse(List.of());
    }
}
