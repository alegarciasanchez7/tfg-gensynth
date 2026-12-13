package com.gensynth.core.ws.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.plugin.api.ConnectorConfigException;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import com.gensynth.core.model.FlowDefinition;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.model.Variable;
import com.gensynth.core.ws.BridgeContext;
import com.gensynth.core.ws.UiBridgeWebSocketServer;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;

import java.io.IOException;
import java.util.*;
import com.gensynth.core.api.IFlowMessageHandler;
import com.gensynth.core.api.IGroupDispatcher;
import com.gensynth.core.api.ITickListener;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.SequentialOrder;
import com.gensynth.core.ws.dispatch.FlowMessagePublisher;
import com.gensynth.core.ws.dispatch.ParallelGroupDispatcher;
import com.gensynth.core.ws.dispatch.SequentialGroupDispatcher;
import com.gensynth.core.ws.dispatch.SequentialGroupsRunner;
import com.gensynth.core.flow.FlowFormats;
import com.gensynth.core.flow.TemplateEngine;
import com.gensynth.core.util.NamingPattern;
import com.gensynth.core.util.UniqueNames;
import com.gensynth.core.flow.variables.VariableConfiguration;
import com.gensynth.core.flow.variables.VariableFactory;
import com.gensynth.core.flow.variables.VariableType;
import com.gensynth.core.flow.variables.DependencyResolver;
import com.gensynth.core.flow.variables.CyclicDependencyException;
import com.gensynth.core.flow.variables.MissingDependencyException;
import com.gensynth.core.flow.variables.InvalidVariableConfigException;

import static com.gensynth.core.ws.BridgeProtocol.FLOW_ID;
import static com.gensynth.core.ws.BridgeProtocol.GROUP_ID;
import static com.gensynth.core.ws.BridgeProtocol.GROUP_NOT_FOUND;
import static com.gensynth.core.ws.BridgeProtocol.INVALID_PAYLOAD;
import static com.gensynth.core.ws.BridgeProtocol.NOT_FOUND;
import static com.gensynth.core.ws.BridgeProtocol.PAUSED;
import static com.gensynth.core.ws.BridgeProtocol.RUNNING;
import static com.gensynth.core.ws.BridgeProtocol.SOURCE_FLOWS;

/**
 * Handles logic for CRUD and execution of simulation Flows.
 *
 * Message generation is driven by the global tick clock: on every tick ({@link #onTick(long)})
 * each enabled flow of every running group that is due (one message every {@code everyTicks}
 * ticks) is handed to its group's {@link IGroupDispatcher}, which sends it following the
 * group's output mode.
 */
public class FlowCommandHandler implements CommandHandler, ITickListener {

    /** A {{tag}} of a flow template; group 1 is the expression inside the braces. */
    private static final java.util.regex.Pattern TEMPLATE_TAG = java.util.regex.Pattern.compile("\\{\\{([^}]+)\\}\\}");
    private static final String CREATE_FLOW = "CREATE_FLOW";
    private static final String TECHNOLOGY = "technology";
    private static final String TOPIC = "topic";
    private static final String INTERVAL = "interval";
    private static final String BURST = "burst";
    private static final String EVERY_TICKS = "everyTicks";
    private static final String TEMPLATE = "template";
    private static final String FORMAT = "format";
    /** Plugin id of File Output. */
    private static final String FILE_TECHNOLOGY = "file";
    private static final String CONNECTOR_CONFIG = "connectorConfig";
    private static final String OUTPUT_ID = "outputId";
    private static final String DISCONNECTED = "disconnected";
    private static final String FLOW_NOT_FOUND = "Flow not found: ";
    private static final String GROUP_SCOPE = "GROUP";
    private static final String GLOBAL_SCOPE = "GLOBAL";
    /** A generated id, as references to variables hold them. */
    private static final java.util.regex.Pattern UUID_PATTERN =
        java.util.regex.Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Start of the message of a group that cannot start because of a broken reference. */
    public static final String BROKEN_REFERENCE = "Broken reference detected: ";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private final BridgeContext ctx;
    private final IFlowMessageHandler messageHandler;
    /** Runs the groups one after another in sequential groups mode; created the first time it is needed. */
    private SequentialGroupsRunner groupsRunner;

    public FlowCommandHandler(BridgeContext ctx) {
        this.ctx = ctx;
        this.messageHandler = new FlowMessagePublisher(ctx);
    }

    @Override
    public void handle(WebSocket conn, JsonNode payload, String commandId) throws IOException {
        // Routed directly by method references in UiBridgeWebSocketServer.
    }

    public void handleCreateFlow(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, CREATE_FLOW);
        String name = server.requireTextField(conn, commandId, payload, "name", INVALID_PAYLOAD, CREATE_FLOW);
        if (groupId == null || name == null) {
            return;
        }
        // A flow sends to an output; without one, it gets an output of its own from its connector settings
        String outputId = requestedOutputId(payload);
        String technology = outputId != null ? payload.path(TECHNOLOGY).asText("")
            : server.requireTextField(conn, commandId, payload, TECHNOLOGY, INVALID_PAYLOAD, CREATE_FLOW);
        if (technology == null) {
            return;
        }
        // Legacy connection fields: the destination is now part of the connector configuration
        String host = payload.path("host").asText("");

        String clientRequestId = payload.path("clientRequestId").asText(null);
        // Bulk creation (Repeater) asks the Core to rename a taken name instead of failing
        boolean autoRename = payload.path("autoRename").asBoolean(false);

        if (outputId == null && ctx.getConnectorCatalogService().findLatestConnector(technology).isEmpty()) {
            server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Connector not found for technology: " + technology, Map.of(TECHNOLOGY, technology));
            return;
        }

        boolean outputCreated = false;
        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().get(groupId);
            if (group == null) {
                server.sendError(conn, commandId, clientRequestId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }

            name = uniqueFlowName(conn, commandId, clientRequestId, group, name, autoRename);
            if (name == null) {
                return;
            }

            String flowId = payload.path(FLOW_ID).asText("");
            if (flowId.isBlank()) {
                flowId = UUID.randomUUID().toString();
            }

            if (findFlowById(group, flowId) != null) {
                server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, "Flow already exists: " + flowId, Map.of(FLOW_ID, flowId));
                return;
            }

            String topic = payload.path(TOPIC).asText("gensynth.data");
            int port = payload.path("port").asInt(5672);
            int interval = Math.max(50, payload.path(INTERVAL).asInt(1000));
            int burst = Math.max(1, payload.path(BURST).asInt(1));
            int everyTicks = Math.max(1, payload.path(EVERY_TICKS).asInt(1));
            String template = payload.path(TEMPLATE).asText("{\"eventId\":\"{{uuid}}\",\"timestamp\":\"{{ts}}\",\"source\":\"gen-synth\",\"value\":{{n}}}");
            String format = payload.path(FORMAT).asText(FlowFormats.JSON);
            Map<String, Object> connectorConfig = parseConnectorConfig(payload.path(CONNECTOR_CONFIG));
            if (outputId != null) {
                SharedOutput output = ctx.getOutputsById().get(outputId);
                if (output == null) {
                    server.sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, unknownOutputMessage(outputId), Map.of(OUTPUT_ID, outputId));
                    return;
                }
                technology = output.getTechnology();
                connectorConfig = new LinkedHashMap<>();
            }

            FlowRuntime flow = new FlowRuntime(
                flowId,
                name,
                technology,
                DISCONNECTED,
                0,
                0,
                false,
                null,
                interval,
                burst,
                topic,
                host,
                port,
                template,
                format,
                true,
                connectorConfig
            );
            group.flows.add(flow);
            flow.everyTicks.set(everyTicks);
            applyEventLoss(flow, payload);
            flow.outputId = outputId;
            if (outputId == null) {
                server.outputCommandHandler.createOwnOutput(group, flow);
                outputCreated = true;
            }
            server.persistState();
            server.sendCreatedResponse(conn, commandId, clientRequestId, flow.toPayload(), "flow_created");
        }

        server.logToBackend("info", SOURCE_FLOWS, "Created flow '" + name + "'", commandId);
        if (outputCreated) {
            server.broadcastOutputsUpdate();
        }
        server.broadcastGroupsUpdate();
    }

    /**
     * @param payload a CREATE_FLOW payload
     * @return the output the new flow sends to, or {@code null} when it gets an output of its own
     */
    private static String requestedOutputId(JsonNode payload) {
        String outputId = payload.path(OUTPUT_ID).asText("");
        return payload.hasNonNull(OUTPUT_ID) && !outputId.isBlank() ? outputId : null;
    }

    /**
     * Checks that the name of a new flow is free in its group, renaming it when asked to.
     *
     * @return the name to use, or {@code null} after sending the error
     */
    private String uniqueFlowName(WebSocket conn, String commandId, String clientRequestId, GroupRuntime group,
                                  String requested, boolean autoRename) {
        String name = requested.trim();
        List<String> takenNames = group.flowNames(null);
        if (!UniqueNames.isTaken(takenNames, name)) {
            return name;
        }
        if (!autoRename) {
            sendDuplicateFlowName(conn, commandId, clientRequestId, name, group.id);
            return null;
        }
        return UniqueNames.makeUnique(name, takenNames);
    }

    public void handleDeleteFlow(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "DELETE_FLOW");
        String flowId = server.requireTextField(conn, commandId, payload, FLOW_ID, INVALID_PAYLOAD, "DELETE_FLOW");
        if (groupId == null || flowId == null) {
            return;
        }

        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().get(groupId);
            if (group == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }

            FlowRuntime flow = findFlowById(group, flowId);
            if (flow == null) {
                server.sendError(conn, commandId, NOT_FOUND, FLOW_NOT_FOUND + flowId, Map.of(FLOW_ID, flowId));
                return;
            }

            closeSession(flowId);
            ctx.getOutputMonitor().forget(flowId);

            server.logToBackend("info", SOURCE_FLOWS, "Deleted flow '" + flow.name + "'", commandId);
            group.flows.remove(flow);
            server.persistState();
        }

        server.sendAck(conn, commandId, "flow_deleted");
        server.broadcastGroupsUpdate();
    }

    public void handleUpdateFlowConfig(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "UPDATE_FLOW_CONFIG");
        String flowId = server.requireTextField(conn, commandId, payload, FLOW_ID, INVALID_PAYLOAD, "UPDATE_FLOW_CONFIG");
        if (groupId == null || flowId == null) {
            return;
        }

        String updatedFlowName;
        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().get(groupId);
            if (group == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }

            FlowRuntime flow = findFlowById(group, flowId);
            if (flow == null) {
                server.sendError(conn, commandId, NOT_FOUND, FLOW_NOT_FOUND + flowId, Map.of(FLOW_ID, flowId));
                return;
            }

            // Generation fields such as the rate, the event loss, the template and the format apply
            // on the next tick, and a new output when the group restarts. The connector belongs to the output.
            if (payload.hasNonNull(TECHNOLOGY) || payload.hasNonNull(CONNECTOR_CONFIG)) {
                server.sendError(conn, commandId, INVALID_PAYLOAD,
                    "The connector of a flow is set in its output: change the output (UPDATE_OUTPUT) or choose another one",
                    Map.of(FLOW_ID, flowId));
                return;
            }
            if (!applyName(conn, commandId, payload, group, flow) || !applyOutput(conn, commandId, payload, flow)) {
                return;
            }
            applySendFields(flow, payload);

            if (payload.hasNonNull("enabled")) {
                boolean enabled = payload.path("enabled").asBoolean();
                flow.enabled = enabled;

                // If we unblock a flow, the group should also appear as unblocked
                if (enabled) {
                    group.enabled = true;
                    openSessionsOfUnlockedFlows(group, List.of(flow));
                }
            }

            server.persistState();
            updatedFlowName = flow.name;
        }

        server.sendAck(conn, commandId, "flow_updated");
        server.logToBackend("info", SOURCE_FLOWS, "Updated config for flow '" + updatedFlowName + "'", commandId);
        server.broadcastGroupsUpdate();
    }

    /**
     * Renames the flow when the payload has a name.
     *
     * @return false when the name is empty or taken (the error is sent and nothing else changes)
     */
    private boolean applyName(WebSocket conn, String commandId, JsonNode payload, GroupRuntime group, FlowRuntime flow) {
        if (!payload.hasNonNull("name")) {
            return true;
        }
        String newName = payload.path("name").asText(flow.name).trim();
        if (newName.isEmpty()) {
            ctx.getServer().sendError(conn, commandId, INVALID_PAYLOAD, "Flow name cannot be empty", Map.of(FLOW_ID, flow.id));
            return false;
        }
        if (UniqueNames.isTaken(group.flowNames(flow.id), newName)) {
            sendDuplicateFlowName(conn, commandId, null, newName, group.id);
            return false;
        }
        flow.name = newName;
        return true;
    }

    /**
     * Points the flow to another output when the payload has the key. Applies the next time the group starts.
     *
     * @return false when the output does not exist (the error is sent and nothing else changes)
     */
    private boolean applyOutput(WebSocket conn, String commandId, JsonNode payload, FlowRuntime flow) {
        if (!payload.has(OUTPUT_ID)) {
            return true;
        }
        JsonNode node = payload.get(OUTPUT_ID);
        String outputId = node.isNull() ? "" : node.asText("");
        if (outputId.isBlank()) {
            ctx.getServer().sendError(conn, commandId, INVALID_PAYLOAD, "A flow needs an output", Map.of(FLOW_ID, flow.id));
            return false;
        }
        SharedOutput output = ctx.getOutputsById().get(outputId);
        if (output == null) {
            ctx.getServer().sendError(conn, commandId, INVALID_PAYLOAD, unknownOutputMessage(outputId), Map.of(OUTPUT_ID, outputId));
            return false;
        }
        flow.outputId = outputId;
        flow.technology = output.getTechnology();
        return true;
    }

    private static String unknownOutputMessage(String outputId) {
        return "Output not found: " + outputId;
    }

    /** Copies the connection target and the generation settings present in the payload. */
    private static void applySendFields(FlowRuntime flow, JsonNode payload) {
        if (payload.hasNonNull("host")) {
            flow.host = payload.path("host").asText(flow.host);
        }
        if (payload.hasNonNull("port")) {
            flow.port = payload.path("port").asInt(flow.port);
        }
        if (payload.hasNonNull(TOPIC)) {
            flow.topic = payload.path(TOPIC).asText(flow.topic);
        }
        if (payload.hasNonNull(INTERVAL)) {
            flow.interval = Math.max(50, payload.path(INTERVAL).asInt(flow.interval));
        }
        if (payload.hasNonNull(BURST)) {
            flow.burst = Math.max(1, payload.path(BURST).asInt(flow.burst));
        }
        if (payload.hasNonNull(EVERY_TICKS)) {
            flow.everyTicks.set(Math.max(1, payload.path(EVERY_TICKS).asInt(flow.everyTicks.get())));
        }
        applyEventLoss(flow, payload);
        if (payload.hasNonNull(TEMPLATE)) {
            flow.template = payload.path(TEMPLATE).asText(flow.template);
        }
        if (payload.hasNonNull(FORMAT)) {
            flow.format = payload.path(FORMAT).asText(flow.format);
        }
    }

    public void handleCloneFlow(WebSocket conn, JsonNode payload, String commandId) {
        UiBridgeWebSocketServer server = ctx.getServer();
        String groupId = server.requireTextField(conn, commandId, payload, GROUP_ID, INVALID_PAYLOAD, "CLONE_FLOW");
        String flowId = server.requireTextField(conn, commandId, payload, FLOW_ID, INVALID_PAYLOAD, "CLONE_FLOW");
        int count = payload.path("count").asInt(1);
        String namingPattern = payload.path("namingPattern").asText("${name} (Clone ${index})");
        if (groupId == null || flowId == null) return;

        String originalName;
        synchronized (ctx.getStateLock()) {
            GroupRuntime group = ctx.getGroupsById().get(groupId);
            if (group == null) {
                server.sendError(conn, commandId, NOT_FOUND, GROUP_NOT_FOUND + groupId, Map.of(GROUP_ID, groupId));
                return;
            }

            FlowRuntime original = findFlowById(group, flowId);
            if (original == null) {
                server.sendError(conn, commandId, NOT_FOUND, FLOW_NOT_FOUND + flowId, Map.of(FLOW_ID, flowId));
                return;
            }
            originalName = original.name;

            for (int i = 1; i <= count; i++) {
                String newFlowId = UUID.randomUUID().toString();
                // A taken name gets the first free " (k)" suffix instead of failing the clone
                String newName = UniqueNames.makeUnique(
                    NamingPattern.apply(namingPattern, original.name, i), group.flowNames(null));

                FlowRuntime clone = new FlowRuntime(
                    newFlowId,
                    newName,
                    original.technology,
                    DISCONNECTED,
                    0,
                    0,
                    false,
                    null,
                    original.interval,
                    original.burst,
                    original.topic,
                    original.host,
                    original.port,
                    original.template,
                    original.format,
                    original.enabled,
                    original.connectorConfig
                );
                clone.copySendSettingsFrom(original);
                group.flows.add(clone);

                // Only its LOCAL variables: a GROUP or GLOBAL one created from the flow also has its id
                Map<Variable, String> flowVars = new LinkedHashMap<>();
                for (Variable variable : ctx.getVariablesById().values()) {
                    if ("LOCAL".equals(variable.getScope()) && original.id.equals(variable.getFlowId())) {
                        flowVars.put(variable, newFlowId);
                    }
                }
                VariableCopies.copy(ctx.getVariablesById(), flowVars, groupId);
            }
            server.persistState();
        }

        server.sendAck(conn, commandId, "flow_cloned");
        server.logToBackend("info", SOURCE_FLOWS, "Cloned flow '" + originalName + "' " + count + " times", commandId);
        server.broadcastGroupsUpdate();
        server.sendVariablesUpdate();
    }

    /**
     * Starts (or resumes) a group: validates its variables and templates, starts one
     * connector per flow and creates the dispatcher of its output mode. Counters are reset
     * when the group starts from stopped, and kept when it resumes from paused.
     *
     * @param group the group to start
     * @throws IllegalStateException on cyclic or broken variable references
     */
    public void startGroupInternal(GroupRuntime group) {
        if (RUNNING.equals(group.status)) {
            return;
        }
        boolean resuming = PAUSED.equals(group.status);

        // Every flow sends through an output: one still without (built before outputs existed) gets its own
        if (group.flows.stream().anyMatch(flow -> flow.outputId == null)
            && ctx.getServer().outputCommandHandler.giveOutputsToFlowsWithout()) {
            ctx.getServer().broadcastOutputsUpdate();
        }
        validateGroupForStart(group);

        ctx.getTemplateEngine().clearVariableCache();
        shutdownDispatcher(group);

        // Release the sessions left over from a previous start (e.g. restarting a paused group)
        // before opening any, so a flow never collides with a target its group still holds
        for (FlowRuntime flow : group.flows) {
            closeSession(flow.id);
        }

        for (FlowRuntime flow : group.flows) {
            if (!resuming) {
                flow.resetCounters();
            }
            flow.meter.reset();
            flow.throughput = 0;

            // A locked flow (or every flow of a locked group) opens no connector, so it creates
            // no output file and never holds a target an enabled flow needs
            if (flow.enabled) {
                openFlowSession(group, flow);
            } else {
                flow.connectionStatus = DISCONNECTED;
                flow.hasError = false;
                flow.errorMessage = null;
            }
        }

        group.setDispatcher(createDispatcher(group));
        group.startTick = 0;
        // The start delay is waited when the group starts, not when it resumes
        group.pendingStartDelay = resuming ? 0 : group.startDelayTicks;
        group.status = RUNNING;
    }

    /**
     * Checks that a group can start: every variable it can use has a valid configuration,
     * there are no circular or broken references, GROUP and GLOBAL variables only read variables
     * of their own scope or a wider one, and item references ({@code .itemX}) only point to Fixed
     * Subset lists. Nothing is opened or changed.
     *
     * @param group the group to check
     * @throws IllegalStateException naming the first problem found
     */
    public void validateGroupForStart(GroupRuntime group) {
        // Validate all variables in the group and perform cycle detection fail-fast
        DependencyResolver resolver = new DependencyResolver();
        try {
            // Messages and cycles name the variables, not their internal ids
            resolver.resolve(reachableConfigurations(group), this::variableName);
        } catch (CyclicDependencyException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } catch (MissingDependencyException e) {
            throw new IllegalStateException(BROKEN_REFERENCE + brokenReferenceMessage(group, e), e);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(BROKEN_REFERENCE + e.getMessage(), e);
        }
        checkSharedDependencies(group);
        checkSharedOutputs(group);

        // Validate flow templates for invalid sub-item access on non-FIXED_SUBSET list strategies
        for (FlowRuntime flow : group.flows) {
            String template = flow.template;
            if (template != null && !template.isEmpty()) {
                java.util.regex.Matcher matcher = TEMPLATE_TAG.matcher(template);
                while (matcher.find()) {
                    checkItemReference(matcher.group(1).trim(), flow, group);
                }
            }
        }
    }

    /**
     * Checks that every GROUP and GLOBAL variable the group can use reads only variables it can
     * reach from its own scope: a GROUP variable the GROUP variables of its group and the GLOBAL
     * ones, a GLOBAL variable only GLOBAL ones. Their value is the same for every flow on a tick,
     * so it cannot come from the LOCAL variables of one flow.
     *
     * @throws IllegalStateException naming the variable and the dependency it cannot read
     */
    private void checkSharedDependencies(GroupRuntime group) {
        Map<String, Variable> variables = ctx.getVariablesById();
        for (Variable variable : variables.values()) {
            if (!TemplateEngine.isShared(variable) || !isReachableFrom(group, variable)) {
                continue;
            }
            boolean groupScope = GROUP_SCOPE.equalsIgnoreCase(variable.getScope());
            String ownerGroupId = groupScope ? variable.getGroupId() : null;
            for (String dependency : TemplateEngine.dependenciesOf(variable)) {
                if (dependency.equals(variable.getName()) || dependency.equals(variable.getId())) {
                    continue;
                }
                if (ctx.getTemplateEngine().findAccessibleVariable(variables, dependency, null, null, ownerGroupId) == null) {
                    throw new IllegalStateException(sharedDependencyMessage(variable, variableName(dependency), groupScope));
                }
            }
        }
    }

    /**
     * Checks the outputs the enabled flows of the group send to: the output must exist, and
     * the enabled flows of every group that write one file through it (File Output) need the same
     * Message Format, which sets the kind of file.
     *
     * @throws IllegalStateException naming the output and the flows that do not match
     */
    private void checkSharedOutputs(GroupRuntime group) {
        for (FlowRuntime flow : group.flows) {
            // A flow still without an output gets one of its own when it starts
            if (!flow.enabled || flow.outputId == null) {
                continue;
            }
            SharedOutput output = ctx.getOutputsById().get(flow.outputId);
            if (output == null) {
                throw new IllegalStateException("Flow '" + flow.name + "' sends to an output that no longer exists; choose another one");
            }
            if (FILE_TECHNOLOGY.equalsIgnoreCase(output.getTechnology())) {
                checkSameFileFormat(output);
            }
        }
    }

    /** The enabled flows of every group that use a File Output output need one file format. */
    private void checkSameFileFormat(SharedOutput output) {
        Map<String, String> formatByFlow = new LinkedHashMap<>();
        for (GroupRuntime anyGroup : ctx.getGroupsById().values()) {
            for (FlowRuntime other : anyGroup.flows) {
                if (other.enabled && output.getId().equals(other.outputId)) {
                    formatByFlow.put(other.name, FlowFormats.fileFormat(other.format, other.template));
                }
            }
        }
        if (new HashSet<>(formatByFlow.values()).size() > 1) {
            throw new IllegalStateException(mixedFormatsMessage(output.getName(), formatByFlow));
        }
    }

    /**
     * Error raised when the flows of one File Output output use different Message Formats.
     *
     * @param outputName   the output
     * @param formatByFlow the file format of each of its flows (json, xml, csv or txt)
     * @return the user-facing message
     */
    public static String mixedFormatsMessage(String outputName, Map<String, String> formatByFlow) {
        StringBuilder flows = new StringBuilder();
        for (Map.Entry<String, String> entry : formatByFlow.entrySet()) {
            if (!flows.isEmpty()) {
                flows.append(", ");
            }
            flows.append(entry.getKey()).append(": ").append(formatLabel(entry.getValue()));
        }
        return "The flows of output '" + outputName + "' use different Message Formats (" + flows
            + "). Use the same format in all of them.";
    }

    private static String formatLabel(String fileFormat) {
        return "txt".equals(fileFormat) ? "PLAIN" : fileFormat.toUpperCase(Locale.ROOT);
    }

    /** Name of the variable with the given id; any other key (already a name) as it is. */
    private String variableName(String key) {
        Variable variable = ctx.getVariablesById().get(key);
        return variable == null ? key : variable.getName();
    }

    /**
     * The broken reference of a group that cannot start, naming the variables and where they
     * are: the variable that reads the missing one and, when it still exists, the variable it
     * reads (deleted, or out of the group's reach, such as a list of another group).
     */
    private String brokenReferenceMessage(GroupRuntime group, MissingDependencyException e) {
        Variable owner = reachableVariable(group, e.getVariable());
        String who = owner == null ? "Variable '" + variableName(e.getVariable()) + "'" : describe(owner);
        who = Character.toUpperCase(who.charAt(0)) + who.substring(1);
        String dependency = e.getDependency();
        Variable target = ctx.getVariablesById().get(dependency);
        if (target != null) {
            return who + " uses the " + describe(target) + ", which the flows of group '" + group.name
                + "' cannot use. Choose one they can use in '" + variableName(e.getVariable()) + "'.";
        }
        if (UUID_PATTERN.matcher(dependency).matches()) {
            return who + " uses a variable that no longer exists. Choose another one in '"
                + variableName(e.getVariable()) + "'.";
        }
        return who + " uses variable '" + dependency + "', which the flows of group '" + group.name + "' do not have.";
    }

    /** The variable the group can use with the given id or, failing that, name; null if there is none. */
    private Variable reachableVariable(GroupRuntime group, String key) {
        Variable byId = ctx.getVariablesById().get(key);
        if (byId != null) {
            return byId;
        }
        for (Variable variable : ctx.getVariablesById().values()) {
            if (key.equals(variable.getName()) && isReachableFrom(group, variable)) {
                return variable;
            }
        }
        return null;
    }

    /**
     * A variable as the user sees it: {@code variable 'x' of flow 'F' (group 'G')},
     * {@code GROUP variable 'x' of group 'G'} or {@code GLOBAL variable 'x'}.
     */
    private String describe(Variable variable) {
        String name = "'" + variable.getName() + "'";
        if (GLOBAL_SCOPE.equalsIgnoreCase(variable.getScope())) {
            return "GLOBAL variable " + name;
        }
        if (GROUP_SCOPE.equalsIgnoreCase(variable.getScope())) {
            GroupRuntime owner = ctx.getGroupsById().get(variable.getGroupId());
            return "GROUP variable " + name + (owner == null ? "" : " of group '" + owner.name + "'");
        }
        for (GroupRuntime anyGroup : ctx.getGroupsById().values()) {
            for (FlowRuntime flow : anyGroup.flows) {
                if (flow.id.equals(variable.getFlowId())) {
                    return "variable " + name + " of flow '" + flow.name + "' (group '" + anyGroup.name + "')";
                }
            }
        }
        return "variable " + name;
    }

    /**
     * Error raised when a GROUP or GLOBAL variable reads a variable outside its reach.
     *
     * @param variable   the GROUP or GLOBAL variable
     * @param dependency the name of the variable it reads
     * @param groupScope whether the variable is a GROUP one
     * @return the user-facing message
     */
    public static String sharedDependencyMessage(Variable variable, String dependency, boolean groupScope) {
        String scope = groupScope ? GROUP_SCOPE : GLOBAL_SCOPE;
        String reachable = groupScope ? "a GROUP variable of its group or a GLOBAL variable" : "a GLOBAL variable";
        String flows = groupScope ? "of their group" : "of every group";
        String unreadable = groupScope ? "LOCAL variables" : "LOCAL or GROUP variables";
        return scope + " variable '" + variable.getName() + "' depends on '" + dependency + "', which is not "
            + reachable + ". " + scope + " variables give the same value to every flow " + flows
            + " on each tick, so they cannot read " + unreadable + ".";
    }

    /**
     * @return the parsed configuration of every variable the group can use, by name and also by
     *         id when it differs (references may use either)
     */
    private Map<String, VariableConfiguration> reachableConfigurations(GroupRuntime group) {
        Map<String, VariableConfiguration> configs = new HashMap<>();
        for (Variable variable : ctx.getVariablesById().values()) {
            if (!isReachableFrom(group, variable)) {
                continue;
            }
            VariableConfiguration vc = parseConfiguration(variable);
            configs.put(variable.getName(), vc);
            if (variable.getId() != null && !variable.getId().equals(variable.getName())) {
                configs.put(variable.getId(), vc);
            }
        }
        return configs;
    }

    /** Whether a flow of the group can use the variable: a global one, one of the group or one of its flows. */
    private static boolean isReachableFrom(GroupRuntime group, Variable variable) {
        if (GLOBAL_SCOPE.equalsIgnoreCase(variable.getScope())) {
            return true;
        }
        if (GROUP_SCOPE.equalsIgnoreCase(variable.getScope()) && group.id.equals(variable.getGroupId())) {
            return true;
        }
        if (!"LOCAL".equalsIgnoreCase(variable.getScope())) {
            return false;
        }
        for (FlowRuntime flow : group.flows) {
            if (flow.id.equals(variable.getFlowId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the variable's generator configuration
     * @throws IllegalStateException naming the variable when its configuration is invalid
     */
    private static VariableConfiguration parseConfiguration(Variable variable) {
        try {
            return VariableFactory.createFromMap(variable.getId(), variable.getType(), variable.getConfig());
        } catch (InvalidVariableConfigException e) {
            // Name the variable as the user sees it, not by its internal id
            throw new IllegalStateException("Invalid configuration for variable '" + variable.getName() + "': "
                + String.join("; ", e.getErrors()), e);
        }
    }

    /**
     * Checks one placeholder of a flow template: an item reference ({@code .itemX}) is only valid
     * on a list with the Fixed Subset strategy.
     *
     * @throws IllegalStateException when the placeholder reads an item of another kind of list
     */
    private void checkItemReference(String fullSpec, FlowRuntime flow, GroupRuntime group) {
        if ("uuid".equals(fullSpec) || "ts".equals(fullSpec) || "n".equals(fullSpec)
            || TemplateEngine.FLOW_NAME_PLACEHOLDER.equals(fullSpec) || !fullSpec.contains(".")) {
            return;
        }
        String scopePart;
        String namePart;
        String[] parts = fullSpec.split("\\.");
        if (parts.length >= 3 && parts[parts.length - 1].toLowerCase().startsWith("item")) {
            scopePart = parts[0].toLowerCase();
            namePart = parts[1];
        } else if (parts.length == 2 && parts[1].toLowerCase().startsWith("item")) {
            scopePart = null;
            namePart = parts[0];
        } else {
            return;
        }

        Variable variable = ctx.getTemplateEngine().findAccessibleVariable(
            ctx.getVariablesById(), namePart, scopePart, flow.id, group.id
        );
        if (variable != null && VariableType.LIST.matches(variable.getType())) {
            Map<String, Object> varConfig = variable.getConfig();
            Object stratObj = varConfig != null ? varConfig.get("selectionStrategy") : null;
            if (stratObj != null && !"FIXED_SUBSET".equalsIgnoreCase(stratObj.toString())) {
                throw new IllegalStateException("Invalid item reference in flow '" + flow.name + "': Variable '" + variable.getName() + "' uses selection strategy '" + stratObj + "' (not 'FIXED_SUBSET') and cannot be referenced with sub-item index (.itemX).");
            }
        }
    }

    /**
     * Sends the error of a group that cannot start (see {@link #validateGroupForStart}):
     * CYCLIC_DEPENDENCY_ERROR with the cycle, BROKEN_REFERENCE_ERROR, or INTERNAL_ERROR with
     * the reason (e.g. an invalid variable configuration).
     *
     * @param server    the bridge server
     * @param conn      the connection that sent the start command
     * @param commandId the command identifier
     * @param ex        the validation failure
     */
    public static void sendStartError(UiBridgeWebSocketServer server, WebSocket conn, String commandId, IllegalStateException ex) {
        String errType = "INTERNAL_ERROR";
        Map<String, Object> details = new HashMap<>();
        if (ex.getCause() instanceof CyclicDependencyException cycle) {
            errType = "CYCLIC_DEPENDENCY_ERROR";
            details.put("cycle", cycle.getCycle());
        } else if (ex.getMessage() != null && ex.getMessage().contains("Broken reference")) {
            errType = "BROKEN_REFERENCE_ERROR";
        }
        server.sendError(conn, commandId, errType, ex.getMessage(), details);
    }

    /**
     * Opens the connector of the given flows when they were unlocked while their group runs:
     * locked flows get no connector at start, so without this they would not send until the
     * group restarts. Flows that already have a connector are left as they are.
     *
     * @param group the flows' group
     * @param flows the flows just unlocked
     */
    public void openSessionsOfUnlockedFlows(GroupRuntime group, Collection<FlowRuntime> flows) {
        if (!RUNNING.equals(group.status) || group.dispatcher() == null) {
            return;
        }
        boolean opened = false;
        for (FlowRuntime flow : flows) {
            if (flow.enabled && !ctx.getConnectorByFlowId().containsKey(flow.id)) {
                opened |= openFlowSession(group, flow);
            }
        }
        if (opened) {
            // The parallel dispatcher only has workers for the flows that had a connector
            shutdownDispatcher(group);
            group.setDispatcher(createDispatcher(group));
        }
    }

    /**
     * Settings of a connector session: File Output also gets the file format of the flow (.json,
     * .xml, .csv or .txt), which is not a setting of its own.
     */
    static Map<String, Object> withFileFormat(String technology, Map<String, Object> connectorConfig, FlowRuntime flow) {
        if (!FILE_TECHNOLOGY.equalsIgnoreCase(technology)) {
            return connectorConfig;
        }
        Map<String, Object> config = new LinkedHashMap<>(connectorConfig);
        config.put(FORMAT, FlowFormats.fileFormat(flow.format, flow.template));
        return config;
    }

    /**
     * Where a flow sends: the connector and settings of its output.
     *
     * @param technology plugin id of the connector
     * @param config     settings the session opens with
     * @param output     the output, or null when the flow has none (or it no longer exists)
     */
    public record ConnectorTarget(String technology, Map<String, Object> config, SharedOutput output) {
    }

    /**
     * @param flow a flow
     * @return the connector the flow sends through; without an output, the connector the flow
     *         was created with and no settings
     */
    public ConnectorTarget connectorTarget(FlowRuntime flow) {
        SharedOutput output = flow.outputId == null ? null : ctx.getOutputsById().get(flow.outputId);
        if (output == null) {
            return new ConnectorTarget(flow.technology, Map.of(), null);
        }
        return new ConnectorTarget(output.getTechnology(),
            withFileFormat(output.getTechnology(), output.getConnectorConfig(), flow), output);
    }

    private boolean openFlowSession(GroupRuntime group, FlowRuntime flow) {
        try {
            ConnectorSession session = openOutputSession(group, flow);
            ctx.getConnectorByFlowId().put(flow.id, session);

            flow.connectionStatus = "connected";
            flow.hasError = false;
            flow.errorMessage = null;
            return true;
        } catch (ConnectorConfigException ex) {
            markConnectorError(flow, "Invalid connector configuration: " + ex.getMessage());
        } catch (Exception | LinkageError ex) {
            markConnectorError(flow, ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
        }
        return false;
    }

    /**
     * Joins the session of the flow's output, opening it if no other flow uses it yet: the flows
     * of one output share one session (one file, one connection). The file of a File Output output
     * is named after the output.
     */
    private ConnectorSession openOutputSession(GroupRuntime group, FlowRuntime flow) throws Exception {
        ConnectorTarget target = connectorTarget(flow);
        SharedOutput output = target.output();
        if (output == null) {
            throw new IllegalStateException("This flow has no output; choose one in the flow");
        }
        return ctx.getSharedSessions().acquire(output.getId(), () -> ctx.getConnectorCatalogService().openSession(
            target.technology(), target.config(),
            new ConnectorContext(output.getName(), group.name, ctx.getCurrentOutputDir())));
    }

    /**
     * Creates the dispatcher of the group's output mode for the flows whose connector started.
     *
     * @param group the group being started
     * @return a parallel or sequential dispatcher
     */
    public IGroupDispatcher createDispatcher(GroupRuntime group) {
        List<FlowRuntime> sendingFlows = new ArrayList<>();
        for (FlowRuntime flow : group.flows) {
            if (ctx.getConnectorByFlowId().containsKey(flow.id)) {
                sendingFlows.add(flow);
            }
        }
        if (OutputMode.fromValue(group.outputMode) == OutputMode.SEQUENTIAL) {
            return new SequentialGroupDispatcher(group, sendingFlows, messageHandler,
                SequentialGroupDispatcher.DEFAULT_QUEUE_CAPACITY, SequentialOrder.fromValue(group.sequentialOrder), new Random());
        }
        return new ParallelGroupDispatcher(group, sendingFlows, messageHandler);
    }

    private void shutdownDispatcher(GroupRuntime group) {
        IGroupDispatcher running = group.dispatcher();
        if (running != null) {
            running.shutdown();
            group.setDispatcher(null);
        }
    }

    /**
     * Pauses a group: no more messages are generated and pending ones are dropped (they stay
     * generated but not sent). Connectors and counters are kept; START_GROUP resumes it.
     *
     * @param group the group to pause
     */
    public void pauseGroupInternal(GroupRuntime group) {
        shutdownDispatcher(group);
        for (FlowRuntime flow : group.flows) {
            flow.throughput = 0;
        }
        group.status = PAUSED;
    }

    /**
     * Resumes a group paused by PAUSE_SYSTEM where it left off: its connectors stay open (so a
     * File Output keeps writing the same file), its counters, first tick and start delay are
     * kept, and only its dispatcher is created again. A flow unlocked while paused gets its
     * connector now. Does nothing to a group that is not paused.
     *
     * @param group the group to resume
     */
    public void resumeGroupInternal(GroupRuntime group) {
        if (!PAUSED.equals(group.status)) {
            return;
        }
        for (FlowRuntime flow : group.flows) {
            if (flow.enabled && !ctx.getConnectorByFlowId().containsKey(flow.id)) {
                openFlowSession(group, flow);
            }
        }
        group.setDispatcher(createDispatcher(group));
        group.status = RUNNING;
    }

    /**
     * Stops a group: shuts down its dispatcher and connectors. Counters are kept so the
     * final numbers stay visible until the group starts again.
     *
     * @param group the group to stop
     */
    public void stopGroupInternal(GroupRuntime group) {
        shutdownDispatcher(group);
        ctx.getTemplateEngine().clearVariableCache();
        for (FlowRuntime flow : group.flows) {
            closeSession(flow.id);

            flow.connectionStatus = DISCONNECTED;
            flow.throughput = 0;
            flow.hasError = false;
            flow.errorMessage = null;
        }

        group.status = "stopped";
    }

    /**
     * Dispatches one global tick: for every running group, the enabled flows that are due on
     * this tick (one message every {@code everyTicks} ticks, counted from the group's first
     * tick, which comes after its start delay) are handed to the group's dispatcher. Paused and
     * stopped groups are skipped.
     *
     * When the groups run in parallel (project setting), each group's dispatcher gets its flows
     * at once; dispatchers never block on network I/O, so a slow group does not delay the others.
     * When they run sequentially, the work of the tick goes to the {@link SequentialGroupsRunner},
     * which runs the groups one after another in the order of the group list.
     *
     * @param tickNumber sequential tick number
     * @return true if at least one message was generated or handed to a sender
     */
    @Override
    public boolean onTick(long tickNumber) {
        List<SequentialGroupsRunner.GroupTick> work = new ArrayList<>();
        synchronized (ctx.getStateLock()) {
            // Snapshot under the lock; generating and publishing happen outside it
            for (GroupRuntime group : ctx.getGroupsById().values()) {
                SequentialGroupsRunner.GroupTick groupWork = groupTick(group, tickNumber);
                if (groupWork != null) {
                    work.add(groupWork);
                }
            }
        }

        if (work.isEmpty()) {
            return false;
        }
        if (ctx.getGroupsMode() == OutputMode.SEQUENTIAL) {
            return groupsRunner().submit(work);
        }
        boolean dispatched = false;
        for (SequentialGroupsRunner.GroupTick groupWork : work) {
            dispatched |= groupWork.dispatcher().dispatch(groupWork.dueFlows(), groupWork.tickNumber(), groupWork.groupTick());
        }
        return dispatched;
    }

    /**
     * Work of one group on a tick. Call it under the state lock.
     *
     * @return the flows of the group due on this tick, or {@code null} when the group is not
     *         running, is still waiting its start delay or has no flow due
     */
    private SequentialGroupsRunner.GroupTick groupTick(GroupRuntime group, long tickNumber) {
        IGroupDispatcher dispatcher = group.dispatcher();
        if (!RUNNING.equals(group.status) || dispatcher == null) {
            return null;
        }
        if (group.startTick == 0) {
            group.startTick = tickNumber + group.pendingStartDelay;
        }
        if (tickNumber < group.startTick) {
            // Still waiting its start delay
            return null;
        }
        List<FlowRuntime> due = new ArrayList<>();
        for (FlowRuntime flow : group.flows) {
            if (flow.enabled
                && ctx.getConnectorByFlowId().containsKey(flow.id)
                && flow.isDueOn(tickNumber, group.startTick)) {
                due.add(flow);
            }
        }
        // Ticks since the group started: same reference as everyTicks, used by the outage rule
        return due.isEmpty() ? null
            : new SequentialGroupsRunner.GroupTick(group, dispatcher, due, tickNumber, tickNumber - group.startTick);
    }

    private synchronized SequentialGroupsRunner groupsRunner() {
        if (groupsRunner == null) {
            groupsRunner = new SequentialGroupsRunner(messageHandler, SequentialGroupsRunner.DEFAULT_TICK_CAPACITY);
        }
        return groupsRunner;
    }

    /**
     * Stops the sequential groups runner, if it was started. Called when the engine shuts down.
     */
    public synchronized void shutdown() {
        if (groupsRunner != null) {
            groupsRunner.shutdown();
            groupsRunner = null;
        }
    }

    /**
     * Applies the optional event loss fields of a CREATE_FLOW or UPDATE_FLOW_CONFIG payload.
     * Missing fields keep the current value; out-of-range values are clamped
     * ({@code lossPercent} to [0, 100], the outage fields to at least 0).
     *
     * @param flow    the flow to update
     * @param payload the command payload
     */
    private static void applyEventLoss(FlowRuntime flow, JsonNode payload) {
        if (payload.path("lossPercent").isNumber()) {
            flow.lossPercent = FlowDefinition.clampPercent(payload.path("lossPercent").asDouble());
        }
        if (payload.path("outageEveryTicks").isNumber()) {
            flow.outageEveryTicks.set(Math.max(0, payload.path("outageEveryTicks").asInt()));
        }
        if (payload.path("outageDurationTicks").isNumber()) {
            flow.outageDurationTicks.set(Math.max(0, payload.path("outageDurationTicks").asInt()));
        }
    }

    private void markConnectorError(FlowRuntime flow, String message) {
        flow.connectionStatus = "error";
        flow.hasError = true;
        flow.errorMessage = message;
        ctx.getTotalErrors().incrementAndGet();
        ctx.getServer().sendLogToAll("error", flow.id, "[" + flow.name + "] " + message);
    }

    /**
     * Closes the connector session of a flow, if open.
     *
     * @param flowId the flow
     */
    public void closeSession(String flowId) {
        ConnectorSession session = ctx.getConnectorByFlowId().remove(flowId);
        if (session == null) {
            return;
        }
        try {
            session.close();
        } catch (Exception ex) {
            ctx.getTotalErrors().incrementAndGet();
            ctx.getServer().logToBackend("warn", "CONNECTORS",
                "Failed to close connector of flow '" + flowName(flowId) + "': " + ex.getMessage(), null);
        }
    }

    /** Name of the flow with the given id, or the id when no group has it (already deleted). */
    private String flowName(String flowId) {
        for (GroupRuntime group : ctx.getGroupsById().values()) {
            for (FlowRuntime flow : group.flows) {
                if (flow.id.equals(flowId)) {
                    return flow.name;
                }
            }
        }
        return flowId;
    }

    /**
     * Error message sent when a flow name is already used in its group.
     *
     * @param name the rejected name
     * @return the user-facing message
     */
    public static String duplicateFlowNameMessage(String name) {
        return "A flow named \"" + name + "\" already exists in this group";
    }

    private void sendDuplicateFlowName(WebSocket conn, String commandId, String clientRequestId, String name, String groupId) {
        ctx.getServer().sendError(conn, commandId, clientRequestId, INVALID_PAYLOAD, duplicateFlowNameMessage(name),
            Map.of("name", name, GROUP_ID, groupId, "reason", "DUPLICATE_FLOW_NAME"));
    }

    public FlowRuntime findFlowById(GroupRuntime group, String flowId) {
        for (FlowRuntime flow : group.flows) {
            if (flow.id.equals(flowId)) {
                return flow;
            }
        }
        return null;
    }

    private Map<String, Object> parseConnectorConfig(JsonNode connectorConfigNode) {
        if (connectorConfigNode == null || connectorConfigNode.isMissingNode() || connectorConfigNode.isNull() || !connectorConfigNode.isObject()) {
            return Map.of();
        }
        return ctx.getObjectMapper().convertValue(connectorConfigNode, MAP_TYPE);
    }

    /**
     * @return true while a group runs or is paused: the simulation (and its recording) goes on
     */
    public boolean hasAnyActiveGroup() {
        for (GroupRuntime group : ctx.getGroupsById().values()) {
            if (RUNNING.equals(group.status) || PAUSED.equals(group.status)) {
                return true;
            }
        }
        return false;
    }
}
