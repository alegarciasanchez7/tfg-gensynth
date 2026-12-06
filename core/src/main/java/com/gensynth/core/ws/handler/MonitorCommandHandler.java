package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.connectors.runtime.FileTarget;
import com.gensynth.core.connectors.runtime.SharedSessionRegistry;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import com.gensynth.core.ws.runtime.OutputMonitor;
import com.gensynth.plugin.api.ConnectorSession;
import org.java_websocket.WebSocket;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;

/**
 * The live monitor of the outputs (SUBSCRIBE_OUTPUT_MONITOR, UNSUBSCRIBE_OUTPUT_MONITOR) and the
 * Open file button (OPEN_OUTPUT_FILE).
 *
 * A UI subscribes to a shared output ({@code outputId}: the messages of every flow that sends to
 * it) or to one flow ({@code flowId}). It gets at once what is kept, then only the new messages,
 * in batches (OUTPUT_MONITOR) sent by {@link #flush()} a few times per second. Nothing is sent
 * while nobody is subscribed.
 */
public class MonitorCommandHandler implements CommandHandler {

    private static final String OUTPUT_ID = "outputId";
    private static final String FLOW_ID = "flowId";

    /** What a UI watches: a shared output or one flow. */
    private record Target(String outputId, String flowId) {
        private Map<String, Object> toPayload() {
            Map<String, Object> payload = new LinkedHashMap<>();
            if (outputId != null) {
                payload.put(OUTPUT_ID, outputId);
            } else {
                payload.put(FLOW_ID, flowId);
            }
            return payload;
        }
    }

    private final BridgeContext ctx;
    /** Per connection, each target it watches and the last message it has. */
    private final Map<WebSocket, Map<Target, Long>> subscriptions = new ConcurrentHashMap<>();

    /**
     * @param ctx shared bridge context
     */
    public MonitorCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) {
        // Routed by method references in UiBridgeWebSocketServer
    }

    /**
     * SUBSCRIBE_OUTPUT_MONITOR {@code { outputId } | { flowId }}: answers with what is kept
     * (OUTPUT_MONITOR with {@code reset: true}) and then sends the new messages as they come.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleSubscribe(WebSocket conn, JsonNode payload, String commandId) {
        Target target = target(conn, commandId, payload, "SUBSCRIBE_OUTPUT_MONITOR");
        if (target == null) {
            return;
        }
        ctx.getServer().sendAck(conn, commandId, "output_monitor_subscribed");
        Map<Target, Long> watched = subscriptions.computeIfAbsent(conn, c -> new ConcurrentHashMap<>());
        synchronized (watched) {
            List<OutputMonitor.Entry> entries = ctx.getOutputMonitor().entries(flowIds(target), 0);
            watched.put(target, entries.isEmpty() ? ctx.getOutputMonitor().lastSeq() : entries.get(entries.size() - 1).seq());
            send(conn, target, entries, true);
        }
    }

    /**
     * UNSUBSCRIBE_OUTPUT_MONITOR {@code { outputId } | { flowId } | {}}: stops one subscription,
     * or every subscription of the connection when the payload names none.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleUnsubscribe(WebSocket conn, JsonNode payload, String commandId) {
        boolean all = payload == null || (!payload.hasNonNull(OUTPUT_ID) && !payload.hasNonNull(FLOW_ID));
        if (all) {
            subscriptions.remove(conn);
        } else {
            Map<Target, Long> watched = subscriptions.get(conn);
            if (watched != null) {
                watched.remove(new Target(text(payload, OUTPUT_ID), payload.hasNonNull(OUTPUT_ID) ? null : text(payload, FLOW_ID)));
            }
        }
        ctx.getServer().sendAck(conn, commandId, "output_monitor_unsubscribed");
    }

    /**
     * OPEN_OUTPUT_FILE {@code { outputId } | { flowId }}: opens, with the application of the
     * system, the file that the output (or the flow's own File Output) is writing. The Core picks
     * the file; the UI never sends a path.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleOpenFile(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        Target target = target(conn, commandId, payload, "OPEN_OUTPUT_FILE");
        if (target == null) {
            return;
        }
        Optional<FileTarget> file = fileTarget(target);
        if (file.isEmpty()) {
            server.sendError(conn, commandId, "NO_FILE", "There is no file yet: it is created when the flows start", target.toPayload());
            return;
        }
        Path path = file.get().file();
        if (!ctx.getFolderOpener().open(path)) {
            server.sendError(conn, commandId, "UNSUPPORTED_OPERATION",
                "This computer cannot open files (no graphical desktop). The file is " + path, Map.of("path", path.toString()));
            return;
        }
        server.sendAck(conn, commandId, "output_file_opened", Map.of("path", path.toString()));
    }

    /**
     * Sends every subscriber the messages recorded since its last batch. Called a few times per
     * second by the engine's scheduler.
     */
    public void flush() {
        for (Map.Entry<WebSocket, Map<Target, Long>> subscription : subscriptions.entrySet()) {
            WebSocket conn = subscription.getKey();
            if (conn != ctx.getServer().getDesktopSocket() && !conn.isOpen()) {
                subscriptions.remove(conn);
                continue;
            }
            Map<Target, Long> watched = subscription.getValue();
            synchronized (watched) {
                for (Map.Entry<Target, Long> entry : watched.entrySet()) {
                    List<OutputMonitor.Entry> fresh = ctx.getOutputMonitor().entries(flowIds(entry.getKey()), entry.getValue());
                    if (!fresh.isEmpty()) {
                        entry.setValue(fresh.get(fresh.size() - 1).seq());
                        send(conn, entry.getKey(), fresh, false);
                    }
                }
            }
        }
    }

    /**
     * Forgets the subscriptions of a closed connection.
     *
     * @param conn the connection
     */
    public void forget(WebSocket conn) {
        subscriptions.remove(conn);
    }

    private void send(WebSocket conn, Target target, List<OutputMonitor.Entry> entries, boolean reset) {
        Map<String, Object> payload = target.toPayload();
        payload.put("reset", reset);
        List<Map<String, Object>> messages = new ArrayList<>();
        for (OutputMonitor.Entry entry : entries) {
            messages.add(entry.toPayload());
        }
        payload.put("messages", messages);
        fileTarget(target).ifPresent(file -> payload.put("file", fileInfo(file)));
        ctx.getServer().sendMessage(conn, "OUTPUT_MONITOR", payload);
    }

    private static Map<String, Object> fileInfo(FileTarget file) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("path", file.file().toString());
        long bytes;
        try {
            bytes = Files.size(file.file());
        } catch (IOException e) {
            bytes = 0;
        }
        info.put("bytes", bytes);
        info.put("messages", file.messagesWritten());
        return info;
    }

    /** The file being written for the target, when its connector writes one and is open. */
    private Optional<FileTarget> fileTarget(Target target) {
        ConnectorSession session;
        if (target.outputId() != null) {
            session = ctx.getSharedSessions().session(target.outputId()).orElse(null);
        } else {
            session = ctx.getConnectorByFlowId().get(target.flowId());
            if (session instanceof SharedSessionRegistry.Handle handle) {
                session = handle.shared();
            }
        }
        return session instanceof FileTarget file ? Optional.of(file) : Optional.empty();
    }

    /** The flows whose messages the target shows. */
    private List<String> flowIds(Target target) {
        if (target.flowId() != null) {
            return List.of(target.flowId());
        }
        List<String> ids = new ArrayList<>();
        synchronized (ctx.getStateLock()) {
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                for (FlowRuntime flow : group.flows) {
                    if (target.outputId().equals(flow.outputId)) {
                        ids.add(flow.id);
                    }
                }
            }
        }
        return ids;
    }

    /** Reads {@code outputId} or {@code flowId}; sends INVALID_PAYLOAD and returns null when neither is given. */
    private Target target(WebSocket conn, String commandId, JsonNode payload, String command) {
        String outputId = payload == null ? null : text(payload, OUTPUT_ID);
        String flowId = payload == null ? null : text(payload, FLOW_ID);
        if (outputId == null && flowId == null) {
            ctx.getServer().sendError(conn, commandId, INVALID_PAYLOAD, command + " requires outputId or flowId", Map.of());
            return null;
        }
        return outputId != null ? new Target(outputId, null) : new Target(null, flowId);
    }

    private static String text(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        return node == null || !node.isTextual() || node.asText().isBlank() ? null : node.asText();
    }
}
