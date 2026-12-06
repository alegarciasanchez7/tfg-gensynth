package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.SequentialOrder;
import com.gensynth.core.model.Variable;
import com.gensynth.core.util.NamingPattern;
import com.gensynth.core.util.UniqueNames;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.gensynth.core.ws.BridgeProtocol.GROUP_ID;
import static com.gensynth.core.ws.BridgeProtocol.GROUP_NOT_FOUND;
import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;
import static com.gensynth.core.ws.BridgeProtocol.NOT_FOUND;
import static com.gensynth.core.ws.BridgeProtocol.SOURCE_GROUPS;

/**
 * Handles group management actions (create, delete, update, clone, start, stop, pause).
 */
public class GroupCommandHandler implements CommandHandler {

    private static final String DESCRIPTION = "description";
    private static final String THREADS = "threads";
    private static final String OUTPUT_MODE = "outputMode";
    private static final String SEQUENTIAL_ORDER = "sequentialOrder";
    private static final String INVALID_OUTPUT_MODE = "outputMode must be 'parallel' or 'sequential'";
    private static final String INVALID_SEQUENTIAL_ORDER = "sequentialOrder must be 'flow', 'random' or 'generated'";
    private static final String INVALID_FLOW_IDS = "flowIds must be a list of flow ids";
    private static final String START_DELAY_TICKS = "startDelayTicks";
    private static final String INVALID_START_DELAY = "startDelayTicks must be a whole number of ticks, 0 or more";
    private static final String INVALID_GROUP_IDS = "groupIds must be a list of group ids";
    private final BridgeContext ctx;
    private final FlowCommandHandler flowHandler;

    public GroupCommandHandler(BridgeContext ctx, FlowCommandHandler flowHandler) {
        this.ctx = ctx;
        this.flowHandler = flowHandler;
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Will be routed by method references directly.
    }

    public void handleCreateGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String name = server.requireTextField(conn, commandId, payload, "name", INVALID_PAYLOAD, "CREATE_GROUP");
        if (name == null) {
            return;
        }

        String clientRequestId = payload.path("clientRequestId").asText(null);

        synchronized (ctx.getStateLock()) {
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                if (UniqueNames.sameName(group.name, name)) {
                    server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Group name already exists", Map.of("name", name));
                    return;
                }
            }

            String id = payload.path(GROUP_ID).asText("");
            if (id.isBlank()) {
                id = UUID.randomUUID().toString();
            }
            String description = payload.path(DESCRIPTION).asText("");
            int threads = Math.max(1, payload.path(THREADS).asInt(1));
            String outputMode = payload.path(OUTPUT_MODE).asText(OutputMode.PARALLEL.wireValue());
            if (!OutputMode.isValid(outputMode)) {
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, INVALID_OUTPUT_MODE, Map.of(OUTPUT_MODE, outputMode));
                return;
            }
            String sequentialOrder = payload.path(SEQUENTIAL_ORDER).asText(SequentialOrder.FLOW.wireValue());
            if (!SequentialOrder.isValid(sequentialOrder)) {
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, INVALID_SEQUENTIAL_ORDER, Map.of(SEQUENTIAL_ORDER, sequentialOrder));
                return;
            }
            Optional<Integer> startDelay = readStartDelay(payload);
            if (startDelay.isEmpty()) {
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, INVALID_START_DELAY,
                    Map.of(START_DELAY_TICKS, payload.path(START_DELAY_TICKS).toString()));
                return;
            }

            GroupRuntime newGroup = new GroupRuntime(id, name, "stopped", description, threads, outputMode, true);
            newGroup.sequentialOrder = SequentialOrder.fromValue(sequentialOrder).wireValue();
            newGroup.startDelayTicks = startDelay.get();
            ctx.getGroupsById().put(id, newGroup);
            server.persistState();

            server.sendCreatedResponse(conn, commandId, clientRequestId, newGroup.toPayload(), "group_created");
        }

        server.logToBackend("info", SOURCE_GROUPS, "Created group '" + name + "'", commandId);
        server.broadcastGroupsUpdate();
    }

    public void handleDeleteGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "DELETE_GROUP");
        if (groupId == null) {
            return;
        }

        String groupName;
        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().remove(groupId);
            if (group == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }
            groupName = group.name;

            flowHandler.stopGroupInternal(group);
            server.persistState();
            ctx.setSystemRunning(flowHandler.hasAnyRunningGroup());
        }

        server.sendAck(conn, commandId, "group_deleted");
        server.logToBackend("info", SOURCE_GROUPS, "Deleted group '" + groupName + "'", commandId);

        server.broadcastGroupsUpdate();
        server.broadcastSystemStatus();
    }

    public void handleUpdateGroupConfig(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "UPDATE_GROUP_CONFIG");
        if (groupId == null) {
            return;
        }

        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().get(groupId);
            if (group == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }

            // Validate every field before changing anything, so a rejected update leaves the group as it was
            Optional<GroupUpdate> update = readGroupUpdate(conn, commandId, payload, group);
            if (update.isEmpty()) {
                return;
            }
            applyGroupUpdate(group, update.get(), payload);

            server.persistState();
        }

        server.sendAck(conn, commandId, "group_updated");
        GroupRuntime group = ctx.getGroupsById().get(groupId);
        server.logToBackend("info", SOURCE_GROUPS, "Updated config for group '" + (group != null ? group.name : groupId) + "'", commandId);
        server.broadcastGroupsUpdate();
    }

    /**
     * Fields of UPDATE_GROUP_CONFIG that are checked before the group changes; null when absent.
     */
    private record GroupUpdate(String name, String outputMode, String sequentialOrder, List<String> flowIds,
                               Integer startDelayTicks) {
    }

    /**
     * Reads and checks the fields of UPDATE_GROUP_CONFIG that can be rejected.
     *
     * @return the fields, or empty when one is invalid (the error has been sent)
     */
    private Optional<GroupUpdate> readGroupUpdate(WebSocket conn, String commandId, JsonNode payload, GroupRuntime group) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String newName = null;
        if (payload.hasNonNull("name")) {
            newName = payload.path("name").asText(group.name).trim();
            if (!isValidGroupName(conn, commandId, group.id, newName)) {
                return Optional.empty();
            }
        }

        String outputMode = null;
        if (payload.hasNonNull(OUTPUT_MODE)) {
            outputMode = payload.path(OUTPUT_MODE).asText("");
            if (!OutputMode.isValid(outputMode)) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, INVALID_OUTPUT_MODE, Map.of(OUTPUT_MODE, outputMode));
                return Optional.empty();
            }
        }

        String sequentialOrder = null;
        if (payload.hasNonNull(SEQUENTIAL_ORDER)) {
            sequentialOrder = payload.path(SEQUENTIAL_ORDER).asText("");
            if (!SequentialOrder.isValid(sequentialOrder)) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, INVALID_SEQUENTIAL_ORDER, Map.of(SEQUENTIAL_ORDER, sequentialOrder));
                return Optional.empty();
            }
        }

        List<String> flowIds = null;
        if (payload.hasNonNull("flowIds")) {
            Optional<List<String>> ids = readIds(payload.path("flowIds"));
            if (ids.isEmpty()) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, INVALID_FLOW_IDS, Map.of(GROUP_ID, group.id));
                return Optional.empty();
            }
            flowIds = ids.get();
        }

        Integer startDelayTicks = null;
        if (payload.hasNonNull(START_DELAY_TICKS)) {
            Optional<Integer> delay = readStartDelay(payload);
            if (delay.isEmpty()) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, INVALID_START_DELAY,
                    Map.of(START_DELAY_TICKS, payload.path(START_DELAY_TICKS).toString()));
                return Optional.empty();
            }
            startDelayTicks = delay.get();
        }
        return Optional.of(new GroupUpdate(newName, outputMode, sequentialOrder, flowIds, startDelayTicks));
    }

    /**
     * Reads the optional {@code startDelayTicks} of CREATE_GROUP or UPDATE_GROUP_CONFIG.
     *
     * @return the delay (0 when absent or null), or empty when it is not a whole number of 0 or more
     */
    private static Optional<Integer> readStartDelay(JsonNode payload) {
        JsonNode node = payload.path(START_DELAY_TICKS);
        if (node.isMissingNode() || node.isNull()) {
            return Optional.of(0);
        }
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.asInt() < 0) {
            return Optional.empty();
        }
        return Optional.of(node.asInt());
    }

    /**
     * @return whether the group can be renamed to the name: not blank and not used by another
     *         group (otherwise the error has been sent)
     */
    private boolean isValidGroupName(WebSocket conn, String commandId, String groupId, String newName) {
        UiBridgeWebSocketServer server = ctx.getServer();
        if (newName.isBlank()) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, "Group name cannot be empty", Map.of(GROUP_ID, groupId));
            return false;
        }
        for (GroupRuntime existing : ctx.getGroupsById().values()) {
            if (!existing.id.equals(groupId) && UniqueNames.sameName(existing.name, newName)) {
                server.sendError(conn, commandId, INVALID_PAYLOAD, "Group name already exists", Map.of("name", newName));
                return false;
            }
        }
        return true;
    }

    /** Applies a checked UPDATE_GROUP_CONFIG to the group. */
    private void applyGroupUpdate(GroupRuntime group, GroupUpdate update, JsonNode payload) {
        if (update.name() != null) {
            group.name = update.name();
        }

        if (payload.hasNonNull(DESCRIPTION)) {
            group.description = payload.path(DESCRIPTION).asText(group.description);
        }

        if (payload.hasNonNull(THREADS)) {
            group.threads = Math.max(1, payload.path(THREADS).asInt(group.threads));
        }

        // Output mode, sequential order and start delay are applied the next time the group starts
        if (update.outputMode() != null) {
            group.outputMode = OutputMode.fromValue(update.outputMode()).wireValue();
        }
        if (update.sequentialOrder() != null) {
            group.sequentialOrder = SequentialOrder.fromValue(update.sequentialOrder()).wireValue();
        }
        if (update.startDelayTicks() != null) {
            group.startDelayTicks = update.startDelayTicks();
        }

        // The flow order applies at once: every tick reads the flow list under the state lock
        if (update.flowIds() != null) {
            group.reorderFlows(update.flowIds());
        }

        if (payload.hasNonNull("enabled")) {
            boolean enabled = payload.path("enabled").asBoolean();
            group.enabled = enabled;
            for (FlowRuntime flow : group.flows) {
                flow.enabled = enabled;
            }
            if (enabled) {
                flowHandler.openSessionsOfUnlockedFlows(group, group.flows);
            }
        }
    }

    /**
     * Handles the REORDER_GROUPS command: changes the order of the groups, which sets the order in
     * which they send on each tick when the groups run in sequential mode. The listed groups go
     * first, in the given order, and the others keep their relative order after them; unknown or
     * repeated ids are ignored. Applies at once.
     *
     * @param conn the WebSocket connection
     * @param payload the JSON payload, e.g. {@code { "groupIds": ["g2", "g1"] }}
     * @param commandId the command identifier
     */
    public void handleReorderGroups(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        Optional<List<String>> groupIds = payload == null ? Optional.empty() : readIds(payload.path("groupIds"));
        if (groupIds.isEmpty()) {
            server.sendError(conn, commandId, INVALID_PAYLOAD, INVALID_GROUP_IDS, Map.of("field", "groupIds"));
            return;
        }

        boolean changed;
        synchronized (ctx.getStateLock()) {
            changed = reorderGroups(ctx.getGroupsById(), groupIds.get());
            if (changed) {
                server.persistState();
            }
        }

        server.sendAck(conn, commandId, "groups_reordered");
        if (changed) {
            server.logToBackend("info", SOURCE_GROUPS, "Changed the order of the groups", commandId);
            server.broadcastGroupsUpdate();
        }
    }

    /**
     * Reorders the groups map: the listed groups go first, in the given order, and the others keep
     * their relative order after them. Unknown or repeated ids are ignored. The caller must hold
     * the state lock.
     *
     * @param groupsById the groups, in their current order (a map that keeps insertion order)
     * @param groupIds   ids of the groups in their new order
     * @return true if the order changed
     */
    static boolean reorderGroups(Map<String, GroupRuntime> groupsById, List<String> groupIds) {
        Map<String, GroupRuntime> ordered = new java.util.LinkedHashMap<>();
        for (String groupId : groupIds) {
            GroupRuntime group = groupsById.get(groupId);
            if (group != null) {
                ordered.putIfAbsent(groupId, group);
            }
        }
        for (Map.Entry<String, GroupRuntime> entry : groupsById.entrySet()) {
            ordered.putIfAbsent(entry.getKey(), entry.getValue());
        }
        if (new ArrayList<>(ordered.keySet()).equals(new ArrayList<>(groupsById.keySet()))) {
            return false;
        }
        groupsById.clear();
        groupsById.putAll(ordered);
        return true;
    }

    /**
     * Reads an array of ids ({@code flowIds} of UPDATE_GROUP_CONFIG, {@code groupIds} of REORDER_GROUPS).
     *
     * @param node the array value
     * @return the ids, or empty if the value is not an array of strings
     */
    private static Optional<List<String>> readIds(JsonNode node) {
        if (!node.isArray()) {
            return Optional.empty();
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual()) {
                return Optional.empty();
            }
            ids.add(item.asText());
        }
        return Optional.of(ids);
    }

    public void handleStartGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "START_GROUP");
        if (groupId == null) {
            return;
        }

        GroupRuntime group = ctx.getGroupsById().get(groupId);
        if (group == null) {
            server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
            return;
        }

        synchronized (ctx.getStateLock()) {
            if (ctx.getCurrentOutputDir() == null) {
                ctx.startOutputSession();
            }
            if (!ctx.isSystemRunning()) {
                ctx.setSystemStartedAt(System.currentTimeMillis());
            }
            try {
                flowHandler.startGroupInternal(group);
                ctx.setSystemRunning(true);
            } catch (IllegalStateException ex) {
                FlowCommandHandler.sendStartError(server, conn, commandId, ex);
                return;
            }
        }

        server.sendAck(conn, commandId, "group_started");
        server.broadcastGroupsUpdate();
        server.broadcastSystemStatus();
        server.broadcastFlowsMetrics();
        server.sendLog(conn, "info", group.id, "Group started");
    }

    public void handleStopGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "STOP_GROUP");
        if (groupId == null) {
            return;
        }

        GroupRuntime group = ctx.getGroupsById().get(groupId);
        if (group == null) {
            server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
            return;
        }

        synchronized (ctx.getStateLock()) {
            flowHandler.stopGroupInternal(group);
            ctx.setSystemRunning(flowHandler.hasAnyRunningGroup());
        }

        server.sendAck(conn, commandId, "group_stopped");
        server.broadcastGroupsUpdate();
        server.broadcastSystemStatus();
        server.broadcastFlowsMetrics();
        server.sendLog(conn, "info", group.id, "Group stopped");
    }

    public void handlePauseGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "PAUSE_GROUP");
        if (groupId == null) {
            return;
        }
        GroupRuntime group = ctx.getGroupsById().get(groupId);
        if (group == null) {
            server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
            return;
        }
        synchronized (ctx.getStateLock()) {
            flowHandler.pauseGroupInternal(group);
        }
        server.sendAck(conn, commandId, "group_paused");
        server.broadcastGroupsUpdate();
        server.broadcastFlowsMetrics();
        server.sendLog(conn, "info", group.id, "Group paused");
    }

    public void handleCloneGroup(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "CLONE_GROUP");
        int count = payload.path("count").asInt(1);
        String namingPattern = payload.path("namingPattern").asText("${name} (Clone ${index})");
        if (groupId == null) return;

        String originalName;
        synchronized (ctx.getStateLock()) {
            GroupRuntime original = ctx.getGroupsById().get(groupId);
            if (original == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }
            originalName = original.name;

            for (int i = 1; i <= count; i++) {
                cloneGroup(original, NamingPattern.apply(namingPattern, original.name, i));
            }
            server.persistState();
        }

        server.sendAck(conn, commandId, "group_cloned");
        server.logToBackend("info", SOURCE_GROUPS, "Cloned group '" + originalName + "' " + count + " times", commandId);
        server.broadcastGroupsUpdate();
        server.sendVariablesUpdate();
    }

    /**
     * Adds a copy of the group with its flows and its flow and group variables.
     *
     * @param original the group to copy
     * @param name     name for the copy; a taken name gets the first free " (k)" suffix
     */
    private void cloneGroup(GroupRuntime original, String name) {
        String newGroupId = UUID.randomUUID().toString();
        // Outputs are named after the group and its flows: a taken name gets the first free " (k)" suffix
        List<String> groupNames = new ArrayList<>();
        for (GroupRuntime existing : ctx.getGroupsById().values()) {
            groupNames.add(existing.name);
        }
        String newName = UniqueNames.makeUnique(name, groupNames);

        GroupRuntime clone = new GroupRuntime(
            newGroupId,
            newName,
            "stopped",
            original.description,
            original.threads,
            original.outputMode,
            original.enabled
        );
        clone.sequentialOrder = original.sequentialOrder;
        clone.startDelayTicks = original.startDelayTicks;

        // Clone flows
        for (FlowRuntime originalFlow : original.flows) {
            String newFlowId = UUID.randomUUID().toString();

            FlowRuntime flowClone = new FlowRuntime(
                newFlowId,
                // Unique already, unless an old project repeated a name in the original group
                UniqueNames.makeUnique(originalFlow.name, clone.flowNames(null)),
                originalFlow.technology,
                "disconnected",
                0,
                0,
                false,
                null,
                originalFlow.interval,
                originalFlow.burst,
                originalFlow.topic,
                originalFlow.host,
                originalFlow.port,
                originalFlow.template,
                originalFlow.format,
                originalFlow.enabled,
                originalFlow.connectorConfig
            );
            flowClone.copySendSettingsFrom(originalFlow);
            clone.flows.add(flowClone);

            // Clone variables for this flow
            cloneVariables(variable -> originalFlow.id.equals(variable.getFlowId()), newFlowId, newGroupId);
        }

        // Clone group-scoped variables
        cloneVariables(variable -> original.id.equals(variable.getGroupId()) && "GROUP".equals(variable.getScope()),
            null, newGroupId);

        ctx.getGroupsById().put(newGroupId, clone);
    }

    /**
     * Copies the variables that match the filter into the given flow and group.
     *
     * @param filter     the variables to copy
     * @param newFlowId  flow of the copies (null for group variables)
     * @param newGroupId group of the copies
     */
    private void cloneVariables(java.util.function.Predicate<Variable> filter, String newFlowId, String newGroupId) {
        List<Variable> matching = new ArrayList<>();
        for (Variable variable : ctx.getVariablesById().values()) {
            if (filter.test(variable)) {
                matching.add(variable);
            }
        }
        for (Variable variable : matching) {
            String newVarId = UUID.randomUUID().toString();
            Variable varClone = new Variable(
                newVarId,
                variable.getName(),
                variable.getScope(),
                variable.getType(),
                variable.getDefaultValue(),
                variable.getConfig(),
                newFlowId,
                newGroupId
            );
            ctx.getVariablesById().put(newVarId, varClone);
        }
    }
}
