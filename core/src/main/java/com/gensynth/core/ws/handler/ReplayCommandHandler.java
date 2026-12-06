package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.api.IReplayService;
import com.gensynth.core.recording.RecordedMessage;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingIndex;
import com.gensynth.core.recording.RecordingTimeline;
import com.gensynth.core.recording.ReplayPage;
import com.gensynth.core.recording.ReplayQuery;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import org.java_websocket.WebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;

/**
 * Replay mode: OPEN_RECORDING, CLOSE_RECORDING and GET_REPLAY_MESSAGES.
 *
 * Opening reads the whole file once (it may take a few seconds for millions of messages), so it
 * runs in the background: the command is answered, and {@code RECORDING_OPENED} broadcast, when
 * the recording is ready.
 */
public class ReplayCommandHandler implements CommandHandler {

    /** Most intervals of the timeline sent with RECORDING_OPENED. */
    static final int TIMELINE_BINS = 500;

    private static final Logger logger = LoggerFactory.getLogger(ReplayCommandHandler.class);
    private static final String FILE_PATH = "filePath";
    private static final String FIELD = "field";
    private static final String SOURCE = "REPLAY";
    private static final String MESSAGES = "messages";

    private final BridgeContext ctx;
    /** RECORDING_OPENED of the open recording, also sent in INITIAL_STATE; null when none is open. */
    private volatile Map<String, Object> opened;

    /**
     * @param ctx the shared bridge context
     */
    public ReplayCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Methods are routed individually by UiBridgeWebSocketServer.
    }

    /**
     * Handles OPEN_RECORDING: {@code { filePath }} of a {@code .gsrec} file. Refused while the
     * simulation runs. The answer ({@code recording}) and RECORDING_OPENED carry the recording.
     *
     * @param conn      the connection
     * @param payload   the payload
     * @param commandId the command identifier
     */
    public void handleOpenRecording(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String raw = payload == null ? "" : payload.path(FILE_PATH).asText("").strip();
        Path file;
        try {
            file = raw.isEmpty() ? null : Path.of(raw).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            file = null;
        }
        if (file == null) {
            server.sendError(conn, commandId, INVALID_PAYLOAD,
                raw.isEmpty() ? "Choose the recording to open" : "Invalid path: " + raw, Map.of(FIELD, FILE_PATH));
            return;
        }
        if (!Files.isRegularFile(file)) {
            server.sendError(conn, commandId, "FILE_NOT_FOUND", "File not found: " + file, Map.of(FIELD, FILE_PATH));
            return;
        }
        if (ctx.isSystemRunning()) {
            server.sendError(conn, commandId, "SIMULATION_RUNNING",
                "Stop the simulation before opening a recording", Map.of());
            return;
        }
        Path target = file;
        ctx.getScheduler().execute(() -> open(conn, target, commandId));
    }

    private void open(WebSocket conn, Path file, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        try {
            RecordingIndex index = service().open(file);
            Map<String, Object> payload = Collections.unmodifiableMap(openedPayload(index));
            opened = payload;
            server.sendAck(conn, commandId, "recording_opened", Map.of("recording", payload));
            server.broadcastMessage("RECORDING_OPENED", payload);
            server.sendLogToAll("info", SOURCE, "Recording opened: " + file + " (" + index.size() + " messages)");
        } catch (IllegalArgumentException ex) {
            opened = null;
            server.sendError(conn, commandId, "INVALID_RECORDING_FILE", ex.getMessage(), Map.of(FILE_PATH, file.toString()));
        } catch (IOException | RuntimeException ex) {
            opened = null;
            logger.error("The recording {} could not be opened", file, ex);
            server.sendError(conn, commandId, "OPEN_FAILED", "The recording could not be opened: " + ex.getMessage(),
                Map.of(FILE_PATH, file.toString()));
        }
    }

    /**
     * Handles CLOSE_RECORDING: closes the open recording and goes back to the editor
     * ({@code RECORDING_CLOSED}). Closing when none is open is not an error.
     *
     * @param conn      the connection
     * @param commandId the command identifier
     */
    public void handleCloseRecording(WebSocket conn, String commandId) {
        closeRecording();
        ctx.getServer().sendAck(conn, commandId, "recording_closed");
    }

    /**
     * Closes the open recording, if any, and tells every UI.
     */
    public void closeRecording() {
        boolean wasOpen = service().isOpen();
        service().close();
        opened = null;
        if (wasOpen) {
            ctx.getServer().broadcastMessage("RECORDING_CLOSED", Map.of());
        }
    }

    /**
     * Handles GET_REPLAY_MESSAGES: {@code { offset, limit, flows?, results?, text? }}. Answers
     * {@code { offset, matched, messages[] }}: the rows of the feed from {@code offset} on, among
     * the {@code matched} messages that pass the filters.
     *
     * @param conn      the connection
     * @param payload   the payload
     * @param commandId the command identifier
     */
    public void handleGetReplayMessages(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        if (!service().isOpen()) {
            server.sendError(conn, commandId, "NO_RECORDING_OPEN", "No recording is open", Map.of());
            return;
        }
        ReplayQuery query;
        try {
            query = query(payload);
        } catch (IllegalArgumentException ex) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, ex.getMessage(), Map.of(FIELD, "results"));
            return;
        }
        try {
            ReplayPage page = service().page(query);
            List<Map<String, Object>> rows = new ArrayList<>(page.rows().size());
            page.rows().forEach(row -> rows.add(messagePayload(row)));
            Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("offset", page.offset());
            answer.put("matched", page.matched());
            answer.put(MESSAGES, rows);
            server.sendAck(conn, commandId, "replay_messages", answer);
        } catch (IllegalStateException ex) {
            server.sendError(conn, commandId, "NO_RECORDING_OPEN", "No recording is open", Map.of());
        } catch (IOException ex) {
            server.sendError(conn, commandId, "READ_FAILED", "The recording could not be read: " + ex.getMessage(), Map.of());
        }
    }

    /**
     * @return RECORDING_OPENED of the open recording, or null when none is open (INITIAL_STATE)
     */
    public Map<String, Object> openedPayload() {
        return opened;
    }

    private IReplayService service() {
        return ctx.getReplayService();
    }

    static ReplayQuery query(JsonNode payload) {
        JsonNode node = payload == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : payload;
        Set<String> flows = new HashSet<>();
        node.path("flows").forEach(flow -> flows.add(flow.asText()));
        Set<RecordedResult> results = EnumSet.noneOf(RecordedResult.class);
        node.path("results").forEach(result -> results.add(RecordedResult.fromWire(result.asText())));
        String text = node.path("text").isTextual() ? node.path("text").asText() : null;
        return new ReplayQuery(node.path("offset").asInt(0), node.path("limit").asInt(ReplayQuery.MAX_LIMIT),
            flows, results, text);
    }

    static Map<String, Object> messagePayload(ReplayPage.Row row) {
        RecordedMessage message = row.message();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("n", message.n());
        payload.put("t", message.time());
        payload.put("dt", row.sincePrevious());
        payload.put("tick", message.tick());
        payload.put("groupId", message.groupId());
        payload.put("flowId", message.flowId());
        payload.put("outputId", message.outputId());
        payload.put("result", message.result().wireValue());
        if (message.error() != null) {
            payload.put("error", message.error());
        }
        payload.put("text", message.text());
        payload.put("values", message.values());
        return payload;
    }

    /**
     * @param index an opened recording
     * @return what the UI shows of it: the file, the header (outputs without passwords), the
     *         totals, the flows with their messages and the timeline
     */
    Map<String, Object> openedPayload(RecordingIndex index) {
        Map<String, Object> payload = new LinkedHashMap<>();
        Path file = index.file();
        payload.put("path", file.toString());
        payload.put("fileName", String.valueOf(file.getFileName()));
        payload.put("bytes", sizeOf(file));
        payload.put("header", index.header());
        payload.put("complete", index.footer() != null);
        payload.put(MESSAGES, index.size());
        payload.put("sent", index.count(RecordedResult.SENT));
        payload.put("failed", index.count(RecordedResult.FAILED));
        payload.put("dropped", index.count(RecordedResult.DROPPED));
        long first = index.size() == 0 ? 0 : index.time(0);
        long last = index.size() == 0 ? 0 : index.time(index.size() - 1);
        payload.put("firstTime", first);
        payload.put("durationMs", Math.max(0, last - first));
        Map<String, Integer> counts = index.flowCounts();
        List<Map<String, Object>> flows = new ArrayList<>();
        index.header().path("flows").forEach(flow -> {
            String id = flow.path("id").asText();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", id);
            entry.put("name", flow.path("name").asText(id));
            entry.put("groupId", flow.path("groupId").asText(null));
            entry.put("outputId", flow.path("outputId").asText(null));
            entry.put(MESSAGES, counts.getOrDefault(id, 0));
            flows.add(entry);
        });
        payload.put("flows", flows);
        RecordingTimeline timeline = index.timeline(TIMELINE_BINS);
        Map<String, Object> bins = new LinkedHashMap<>();
        bins.put("startMs", timeline.startMs());
        bins.put("binMs", timeline.binMs());
        bins.put("total", timeline.total());
        bins.put("failed", timeline.failed());
        payload.put("timeline", bins);
        return payload;
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException ex) {
            return 0;
        }
    }
}
