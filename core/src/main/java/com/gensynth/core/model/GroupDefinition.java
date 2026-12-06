package com.gensynth.core.model;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Represents a Group Definition (configuration) in the gen-synth system.
 *
 * A Group is a logical container for multiple Flows with shared configuration:
 * - Name and description
 * - Output mode ({@link OutputMode}: parallel or sequential)
 * - Sequential order ({@link SequentialOrder}), used by sequential groups only
 * - Start delay: ticks the group waits after it starts before sending its first messages
 * - Number of threads (legacy: kept for file compatibility, ignored by the engine)
 * - Enabled/disabled state
 *
 * GroupDefinition captures the persistent configuration, while runtime state
 * (running/stopped, metrics) is maintained separately in GroupRuntime.
 */
public class GroupDefinition {
    private final String groupId;
    private String name;
    private String description;
    private boolean enabled;
    private int threads;
    private String outputMode;
    private String sequentialOrder = SequentialOrder.FLOW.wireValue();
    private int startDelayTicks;
    private final Map<String, FlowDefinition> flows;
    private final Instant createdAt;
    private Instant updatedAt;

    /**
     * Constructor for GroupDefinition.
     *
     * @param groupId Unique identifier (UUID format)
     * @param name Human-readable name
     * @param description Group description
     * @param threads Legacy number of threads (ignored by the engine)
     * @param outputMode Output mode; normalized with {@link OutputMode#fromValue(String)}
     */
    public GroupDefinition(String groupId, String name, String description, int threads, String outputMode) {
        this.groupId = Objects.requireNonNull(groupId, "groupId cannot be null");
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.description = description != null ? description : "";
        this.enabled = true;
        this.threads = Math.max(1, threads);
        this.outputMode = OutputMode.fromValue(outputMode).wireValue();
        // Insertion order matters: sequential groups generate messages in flow order
        this.flows = new LinkedHashMap<>();
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    // ─────────────────────────────────────────────────────────────
    // Getters
    // ─────────────────────────────────────────────────────────────

    public String getGroupId() {
        return groupId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getThreads() {
        return threads;
    }

    public String getOutputMode() {
        return outputMode;
    }

    /**
     * @return the sequential order wire value ("flow", "random" or "generated")
     */
    public String getSequentialOrder() {
        return sequentialOrder;
    }

    /**
     * @return ticks the group waits after it starts (from stopped) before sending; 0 = none
     */
    public int getStartDelayTicks() {
        return startDelayTicks;
    }

    public Map<String, FlowDefinition> getFlows() {
        return new LinkedHashMap<>(flows);
    }

    public int getFlowCount() {
        return flows.size();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    // ─────────────────────────────────────────────────────────────
    // Setters (for updates)
    // ─────────────────────────────────────────────────────────────

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.updatedAt = Instant.now();
    }

    public void setDescription(String description) {
        this.description = description != null ? description : "";
        this.updatedAt = Instant.now();
    }

    /**
     * Sets the enabled state of the group and propagates it to all flows.
     * @param enabled the new state
     */
    public void setEnabled(boolean enabled) {
        setEnabled(enabled, true);
    }

    /**
     * Sets the enabled state of the group with optional propagation to child flows.
     * @param enabled the new state
     * @param propagate if true, all children flows will be updated to match this state
     */
    public void setEnabled(boolean enabled, boolean propagate) {
        this.enabled = enabled;
        this.updatedAt = Instant.now();
        if (propagate) {
            // Propagate to all flows
            for (FlowDefinition flow : flows.values()) {
                flow.setEnabled(enabled);
            }
        }
    }

    public void setThreads(int threads) {
        this.threads = Math.max(1, threads);
        this.updatedAt = Instant.now();
    }

    public void setOutputMode(String outputMode) {
        this.outputMode = OutputMode.fromValue(outputMode).wireValue();
        this.updatedAt = Instant.now();
    }

    /**
     * Sets the order of the messages due on the same tick in a sequential group.
     *
     * @param sequentialOrder raw value; normalized with {@link SequentialOrder#fromValue(String)}
     */
    public void setSequentialOrder(String sequentialOrder) {
        this.sequentialOrder = SequentialOrder.fromValue(sequentialOrder).wireValue();
        this.updatedAt = Instant.now();
    }

    /**
     * Sets the ticks the group waits after it starts before sending its first messages.
     *
     * @param startDelayTicks the delay; negative values become 0
     */
    public void setStartDelayTicks(int startDelayTicks) {
        this.startDelayTicks = Math.max(0, startDelayTicks);
        this.updatedAt = Instant.now();
    }

    // ─────────────────────────────────────────────────────────────
    // Flow Management
    // ─────────────────────────────────────────────────────────────

    /**
     * Adds a flow to this group.
     *
     * @param flow FlowDefinition to add
     * @throws IllegalArgumentException if flow already exists
     */
    public void addFlow(FlowDefinition flow) {
        Objects.requireNonNull(flow, "flow cannot be null");
        if (flows.containsKey(flow.getFlowId())) {
            throw new IllegalArgumentException("Flow with id " + flow.getFlowId() + " already exists in group " + groupId);
        }
        flows.put(flow.getFlowId(), flow);
        this.updatedAt = Instant.now();
    }

    /**
     * Removes a flow from this group.
     *
     * @param flowId ID of flow to remove
     * @return true if flow was removed, false if not found
     */
    public boolean removeFlow(String flowId) {
        boolean removed = flows.remove(flowId) != null;
        if (removed) {
            this.updatedAt = Instant.now();
        }
        return removed;
    }

    /**
     * Gets a flow by ID.
     *
     * @param flowId ID of flow to retrieve
     * @return FlowDefinition or null if not found
     */
    public FlowDefinition getFlow(String flowId) {
        return flows.get(flowId);
    }

    /**
     * Checks if a flow with the given ID exists in this group.
     *
     * @param flowId ID of flow to check
     * @return true if flow exists, false otherwise
     */
    public boolean hasFlow(String flowId) {
        return flows.containsKey(flowId);
    }

    /**
     * Gets all flows in this group.
     *
     * @return Map of flowId -> FlowDefinition, in insertion order
     */
    public Map<String, FlowDefinition> getAllFlows() {
        return new LinkedHashMap<>(flows);
    }

    // ─────────────────────────────────────────────────────────────
    // Serialization
    // ─────────────────────────────────────────────────────────────

    /**
     * Converts this GroupDefinition to a payload map suitable for JSON serialization.
     *
     * @return Map representation of this GroupDefinition
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", groupId);
        payload.put("name", name);
        payload.put("description", description);
        payload.put("enabled", enabled);
        payload.put("threads", threads);
        payload.put("outputMode", outputMode);
        payload.put("sequentialOrder", sequentialOrder);
        payload.put("startDelayTicks", startDelayTicks);
        
        java.util.List<Map<String, Object>> flowsPayload = new java.util.ArrayList<>();
        for (FlowDefinition flow : flows.values()) {
            flowsPayload.add(flow.toPayload());
        }
        payload.put("flows", flowsPayload);
        
        payload.put("createdAt", createdAt.toString());
        payload.put("updatedAt", updatedAt.toString());
        return payload;
    }

    /**
     * Creates a GroupDefinition from a payload map (used during deserialization).
     *
     * @param payload Map containing group data
     * @return GroupDefinition instance
     */
    public static GroupDefinition fromPayload(Map<String, Object> payload) {
        String groupId = (String) payload.get("id");
        String name = (String) payload.get("name");
        String description = (String) payload.get("description");
        Object threadsObj = payload.get("threads");
        int threads = threadsObj instanceof Number threadCount ? threadCount.intValue() : 1;
        Object outputModeObj = payload.get("outputMode");
        String outputMode = outputModeObj instanceof String text ? text : null;

        GroupDefinition group = new GroupDefinition(groupId, name, description, threads, outputMode);
        Object sequentialOrderObj = payload.get("sequentialOrder");
        group.sequentialOrder = SequentialOrder.fromValue(
            sequentialOrderObj instanceof String text ? text : null).wireValue();
        // Projects saved before the start delay existed start at once
        Object startDelayObj = payload.get("startDelayTicks");
        group.startDelayTicks = startDelayObj instanceof Number delay ? Math.max(0, delay.intValue()) : 0;
        
        @SuppressWarnings("unchecked")
        java.util.List<Map<String, Object>> flowsPayload = (java.util.List<Map<String, Object>>) payload.get("flows");
        if (flowsPayload != null) {
            for (Map<String, Object> flowData : flowsPayload) {
                // Ensure groupId is present in flowData (UI might omit it as flows are nested)
                if (!flowData.containsKey("groupId")) {
                    flowData.put("groupId", groupId);
                }
                FlowDefinition flow = FlowDefinition.fromPayload(flowData);
                group.flows.put(flow.getFlowId(), flow);
            }
        }

        Boolean enabled = (Boolean) payload.get("enabled");
        if (enabled != null) {
            group.setEnabled(enabled, false); // Do not propagate to flows during load
        }

        return group;
    }

    @Override
    public String toString() {
        return "GroupDefinition{" +
            "groupId='" + groupId + '\'' +
            ", name='" + name + '\'' +
            ", description='" + description + '\'' +
            ", enabled=" + enabled +
            ", threads=" + threads +
            ", outputMode='" + outputMode + '\'' +
            ", sequentialOrder='" + sequentialOrder + '\'' +
            ", startDelayTicks=" + startDelayTicks +
            ", flowCount=" + flows.size() +
            ", createdAt=" + createdAt +
            ", updatedAt=" + updatedAt +
            '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof GroupDefinition)) return false;
        GroupDefinition that = (GroupDefinition) o;
        return Objects.equals(groupId, that.groupId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(groupId);
    }
}
