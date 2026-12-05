package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.util.UniqueNames;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;
import static com.gensynth.core.ws.BridgeProtocol.NOT_FOUND;

/**
 * Handles the shared outputs of the project (CREATE_OUTPUT, UPDATE_OUTPUT, DELETE_OUTPUT): a
 * connector set up once that flows of any group can send to. Every change is saved and broadcast
 * as OUTPUTS_UPDATE; connection settings apply the next time the flows that use it start.
 */
public class OutputCommandHandler implements CommandHandler {

    private static final String OUTPUT_ID = "outputId";
    private static final String NAME = "name";
    private static final String TECHNOLOGY = "technology";
    private static final String CONNECTOR_CONFIG = "connectorConfig";
    private static final String SOURCE_OUTPUTS = "OUTPUTS";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final BridgeContext ctx;

    /**
     * @param ctx shared bridge context
     */
    public OutputCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) {
        // Routed by method references in UiBridgeWebSocketServer
    }

    /**
     * CREATE_OUTPUT {@code { name, technology, connectorConfig?, outputId?, clientRequestId? }}:
     * adds a shared output. The name must be unique (trimmed, ignoring case) and the connector
     * installed.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleCreateOutput(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String clientRequestId = payload.path("clientRequestId").asText(null);
        String name = payload.path(NAME).asText("").trim();
        String technology = payload.path(TECHNOLOGY).asText("").trim();
        SharedOutput created;
        synchronized (ctx.getStateLock()) {
            if (!isValidName(conn, commandId, clientRequestId, null, name) || !isInstalled(conn, commandId, clientRequestId, technology)) {
                return;
            }
            String id = payload.path(OUTPUT_ID).asText("");
            if (id.isBlank()) {
                id = UUID.randomUUID().toString();
            }
            if (ctx.getOutputsById().containsKey(id)) {
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Shared output already exists: " + id, Map.of(OUTPUT_ID, id));
                return;
            }
            created = new SharedOutput(id, name, technology, config(payload.path(CONNECTOR_CONFIG)));
            ctx.getOutputsById().put(id, created);
            server.persistState();
            server.sendCreatedResponse(conn, commandId, clientRequestId, created.toPayload(), "output_created");
        }
        server.logToBackend("info", SOURCE_OUTPUTS, "Created shared output '" + created.getName() + "'", commandId);
        server.broadcastOutputsUpdate();
    }

    /**
     * UPDATE_OUTPUT {@code { outputId, name?, technology?, connectorConfig? }}: changes a shared
     * output. Every field is checked before anything changes; the connection settings apply the
     * next time its flows start.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleUpdateOutput(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String outputId = server.requireTextField(conn, commandId, payload, OUTPUT_ID, INVALID_PAYLOAD, "UPDATE_OUTPUT");
        if (outputId == null) {
            return;
        }
        String name;
        synchronized (ctx.getStateLock()) {
            SharedOutput output = find(conn, commandId, outputId);
            if (output == null) {
                return;
            }
            String newName = payload.hasNonNull(NAME) ? payload.path(NAME).asText("").trim() : null;
            String newTechnology = payload.hasNonNull(TECHNOLOGY) ? payload.path(TECHNOLOGY).asText("").trim() : null;
            if ((newName != null && !isValidName(conn, commandId, null, outputId, newName))
                || (newTechnology != null && !isInstalled(conn, commandId, null, newTechnology))) {
                return;
            }
            if (newName != null) {
                output.setName(newName);
            }
            if (newTechnology != null) {
                output.setTechnology(newTechnology);
            }
            if (payload.hasNonNull(CONNECTOR_CONFIG) && payload.get(CONNECTOR_CONFIG).isObject()) {
                output.setConnectorConfig(config(payload.get(CONNECTOR_CONFIG)));
            }
            server.persistState();
            name = output.getName();
        }
        server.sendAck(conn, commandId, "output_updated");
        server.logToBackend("info", SOURCE_OUTPUTS, "Updated shared output '" + name + "'", commandId);
        server.broadcastOutputsUpdate();
    }

    /**
     * DELETE_OUTPUT {@code { outputId }}: deletes a shared output that no flow uses. While flows
     * use it the answer is an error {@code OUTPUT_IN_USE} that lists them, and nothing changes.
     *
     * @param conn      the connection
     * @param payload   the command payload
     * @param commandId the command identifier
     */
    public void handleDeleteOutput(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String outputId = server.requireTextField(conn, commandId, payload, OUTPUT_ID, INVALID_PAYLOAD, "DELETE_OUTPUT");
        if (outputId == null) {
            return;
        }
        String name;
        synchronized (ctx.getStateLock()) {
            SharedOutput output = find(conn, commandId, outputId);
            if (output == null) {
                return;
            }
            List<Map<String, Object>> users = users(outputId);
            if (!users.isEmpty()) {
                server.sendError(conn, commandId, "OUTPUT_IN_USE", inUseMessage(output.getName(), users.size()),
                    Map.of(OUTPUT_ID, outputId, "flows", users));
                return;
            }
            ctx.getOutputsById().remove(outputId);
            server.persistState();
            name = output.getName();
        }
        server.sendAck(conn, commandId, "output_deleted");
        server.logToBackend("info", SOURCE_OUTPUTS, "Deleted shared output '" + name + "'", commandId);
        server.broadcastOutputsUpdate();
    }

    /**
     * Error message of a shared output that cannot be deleted.
     *
     * @param name  the output
     * @param flows how many flows use it
     * @return the user-facing message
     */
    public static String inUseMessage(String name, int flows) {
        return "Cannot delete '" + name + "': it is used by " + flows + (flows == 1 ? " flow" : " flows")
            + ". Point them to another output or to their own connector first.";
    }

    /** The flows that send to an output, as {@code { groupId, groupName, flowId, flowName }}. */
    private List<Map<String, Object>> users(String outputId) {
        List<Map<String, Object>> users = new ArrayList<>();
        for (GroupRuntime group : ctx.getGroupsById().values()) {
            for (FlowRuntime flow : group.flows) {
                if (outputId.equals(flow.outputId)) {
                    Map<String, Object> user = new LinkedHashMap<>();
                    user.put("groupId", group.id);
                    user.put("groupName", group.name);
                    user.put("flowId", flow.id);
                    user.put("flowName", flow.name);
                    users.add(user);
                }
            }
        }
        return users;
    }

    private SharedOutput find(WebSocket conn, String commandId, String outputId) {
        SharedOutput output = ctx.getOutputsById().get(outputId);
        if (output == null) {
            ctx.getServer().sendError(conn, commandId, NOT_FOUND, "Shared output not found: " + outputId, Map.of(OUTPUT_ID, outputId));
        }
        return output;
    }

    /** A name that is not blank and no other output has. */
    private boolean isValidName(WebSocket conn, String commandId, String clientRequestId, String outputId, String name) {
        if (name.isBlank()) {
            ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Shared output name cannot be empty", Map.of(NAME, name));
            return false;
        }
        for (SharedOutput other : ctx.getOutputsById().values()) {
            if (!other.getId().equals(outputId) && UniqueNames.sameName(other.getName(), name)) {
                ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD,
                    "A shared output named \"" + name + "\" already exists", Map.of(NAME, name));
                return false;
            }
        }
        return true;
    }

    private boolean isInstalled(WebSocket conn, String commandId, String clientRequestId, String technology) {
        if (technology.isBlank() || ctx.getConnectorCatalogService().findLatestConnector(technology).isEmpty()) {
            ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD,
                "Connector not found for technology: " + technology, Map.of(TECHNOLOGY, technology));
            return false;
        }
        return true;
    }

    private Map<String, Object> config(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        return ctx.getObjectMapper().convertValue(node, MAP_TYPE);
    }
}
