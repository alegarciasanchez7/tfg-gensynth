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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;
import static com.gensynth.core.ws.BridgeProtocol.NOT_FOUND;

/**
 * Handles the outputs of the project (CREATE_OUTPUT, UPDATE_OUTPUT, DELETE_OUTPUT): a connector
 * set up once that every flow sends through. Several flows, of any group, may send to one output,
 * which they then share. Every change is saved and broadcast as OUTPUTS_UPDATE; connection
 * settings apply the next time the flows that use it start.
 */
public class OutputCommandHandler implements CommandHandler {

    private static final String OUTPUT_ID = "outputId";
    private static final String NAME = "name";
    private static final String TECHNOLOGY = "technology";
    private static final String CONNECTOR_CONFIG = "connectorConfig";
    private static final String SOURCE_OUTPUTS = "OUTPUTS";
    private static final String FILE_TECHNOLOGY = "file";
    private static final String FILE_NAME = "fileName";
    private static final String OUTPUT_DIR = "outputDir";
    /** Settings the Core sets when a session opens, never kept in an output. */
    private static final Set<String> CORE_SET_FIELDS = Set.of("format", "sharedOutput");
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
     * adds an output. The name must be unique (trimmed, ignoring case) and the connector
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
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Output already exists: " + id, Map.of(OUTPUT_ID, id));
                return;
            }
            created = new SharedOutput(id, name, technology, config(payload.path(CONNECTOR_CONFIG)));
            ctx.getOutputsById().put(id, created);
            server.persistState();
            server.sendCreatedResponse(conn, commandId, clientRequestId, created.toPayload(), "output_created");
        }
        server.logToBackend("info", SOURCE_OUTPUTS, "Created output '" + created.getName() + "'", commandId);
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
            String newName = optionalText(payload, NAME);
            String newTechnology = optionalText(payload, TECHNOLOGY);
            if ((newName != null && !isValidName(conn, commandId, null, outputId, newName))
                || (newTechnology != null && !isInstalled(conn, commandId, null, newTechnology))) {
                return;
            }
            if (newName != null) {
                output.setName(newName);
            }
            if (newTechnology != null) {
                changeTechnology(output, newTechnology);
            }
            if (payload.hasNonNull(CONNECTOR_CONFIG) && payload.get(CONNECTOR_CONFIG).isObject()) {
                output.setConnectorConfig(config(payload.get(CONNECTOR_CONFIG)));
            }
            server.persistState();
            name = output.getName();
        }
        server.sendAck(conn, commandId, "output_updated");
        server.logToBackend("info", SOURCE_OUTPUTS, "Updated output '" + name + "'", commandId);
        server.broadcastOutputsUpdate();
    }

    /**
     * @return the trimmed text of an optional field, or {@code null} when the payload does not set it
     */
    private static String optionalText(JsonNode payload, String field) {
        return payload.hasNonNull(field) ? payload.path(field).asText("").trim() : null;
    }

    /** Changes the connector of an output; its flows show the connector they send through. */
    private void changeTechnology(SharedOutput output, String technology) {
        output.setTechnology(technology);
        for (GroupRuntime group : ctx.getGroupsById().values()) {
            for (FlowRuntime flow : group.flows) {
                if (output.getId().equals(flow.outputId)) {
                    flow.technology = technology;
                }
            }
        }
    }

    /**
     * DELETE_OUTPUT {@code { outputId }}: deletes an output that no flow uses. While flows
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
        server.logToBackend("info", SOURCE_OUTPUTS, "Deleted output '" + name + "'", commandId);
        server.broadcastOutputsUpdate();
    }

    /**
     * Error message of an output that cannot be deleted.
     *
     * @param name  the output
     * @param flows how many flows use it
     * @return the user-facing message
     */
    public static String inUseMessage(String name, int flows) {
        return "Cannot delete '" + name + "': it is used by " + flows + (flows == 1 ? " flow" : " flows")
            + ". Point them to another output first.";
    }

    /**
     * Gives every flow without an output an output of its own, with the flow's connector and
     * settings: the flows of projects saved before outputs existed, which had their own
     * connector, keep sending exactly where they did. Call with the state lock held.
     *
     * @return true when an output was created
     */
    public boolean giveOutputsToFlowsWithout() {
        boolean created = false;
        for (GroupRuntime group : ctx.getGroupsById().values()) {
            for (FlowRuntime flow : group.flows) {
                if (flow.outputId == null) {
                    createOwnOutput(group, flow);
                    created = true;
                }
            }
        }
        return created;
    }

    /**
     * Creates an output with the flow's connector and settings and points the flow to it. The
     * output is named after the flow ("Group - Flow" when another output has that name). A File
     * Output file name that another output already writes in the same folder gets the group name
     * in front, since the file no longer goes into a group sub-folder. Call with the state lock held.
     *
     * @param group the group of the flow
     * @param flow  a flow without an output
     * @return the new output
     */
    public SharedOutput createOwnOutput(GroupRuntime group, FlowRuntime flow) {
        List<String> names = ctx.getOutputsById().values().stream().map(SharedOutput::getName).toList();
        String name = flow.name;
        if (UniqueNames.isTaken(names, name)) {
            name = UniqueNames.makeUnique(group.name + " - " + flow.name, names);
        }
        Map<String, Object> config = new LinkedHashMap<>(flow.connectorConfig == null ? Map.of() : flow.connectorConfig);
        config.keySet().removeAll(CORE_SET_FIELDS);
        if (FILE_TECHNOLOGY.equalsIgnoreCase(flow.technology) && isFileTaken(config, name)) {
            config.put(FILE_NAME, group.name + " - " + fileName(config, name));
        }
        SharedOutput output = new SharedOutput(UUID.randomUUID().toString(), name, flow.technology, config);
        ctx.getOutputsById().put(output.getId(), output);
        flow.outputId = output.getId();
        flow.connectorConfig = new LinkedHashMap<>();
        return output;
    }

    /** Whether another File Output output already writes a file of that name in that folder. */
    private boolean isFileTaken(Map<String, Object> config, String outputName) {
        Set<String> taken = new HashSet<>();
        for (SharedOutput other : ctx.getOutputsById().values()) {
            if (FILE_TECHNOLOGY.equalsIgnoreCase(other.getTechnology())) {
                taken.add(fileKey(other.getConnectorConfig(), other.getName()));
            }
        }
        return taken.contains(fileKey(config, outputName));
    }

    private static String fileKey(Map<String, Object> config, String outputName) {
        return String.valueOf(config.getOrDefault(OUTPUT_DIR, "")).trim() + "|" + fileName(config, outputName).toLowerCase(Locale.ROOT);
    }

    /** The file name an output writes: its File name, or its own name when it is empty. */
    private static String fileName(Map<String, Object> config, String outputName) {
        Object fileName = config.get(FILE_NAME);
        return fileName == null || String.valueOf(fileName).isBlank() ? outputName : String.valueOf(fileName).trim();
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
            ctx.getServer().sendError(conn, commandId, NOT_FOUND, "Output not found: " + outputId, Map.of(OUTPUT_ID, outputId));
        }
        return output;
    }

    /** A name that is not blank and no other output has. */
    private boolean isValidName(WebSocket conn, String commandId, String clientRequestId, String outputId, String name) {
        if (name.isBlank()) {
            ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Output name cannot be empty", Map.of(NAME, name));
            return false;
        }
        for (SharedOutput other : ctx.getOutputsById().values()) {
            if (!other.getId().equals(outputId) && UniqueNames.sameName(other.getName(), name)) {
                ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD,
                    "An output named \"" + name + "\" already exists", Map.of(NAME, name));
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
