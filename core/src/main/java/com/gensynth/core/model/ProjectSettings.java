package com.gensynth.core.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Project-wide simulation settings, saved with the project file and the backend state: the tick
 * clock and how the groups run relative to each other.
 *
 * @param tick       tick clock settings
 * @param groupsMode how the groups run on each tick: {@link OutputMode#PARALLEL}, each on its own
 *                   (the behavior before this setting existed), or {@link OutputMode#SEQUENTIAL},
 *                   one after another in the order of the group list
 */
public record ProjectSettings(TickSettings tick, OutputMode groupsMode) {

    private static final Logger logger = LoggerFactory.getLogger(ProjectSettings.class);

    /** Key of the groups mode in the payload. */
    public static final String GROUPS_MODE = "groupsMode";

    // Both settings are required
    public ProjectSettings {
        Objects.requireNonNull(tick, "tick cannot be null");
        Objects.requireNonNull(groupsMode, "groupsMode cannot be null");
    }

    /**
     * Settings with the given tick and the groups running in parallel.
     *
     * @param tick tick clock settings
     */
    public ProjectSettings(TickSettings tick) {
        this(tick, OutputMode.PARALLEL);
    }

    /**
     * @param newTick the new tick clock settings
     * @return these settings with another tick
     */
    public ProjectSettings withTick(TickSettings newTick) {
        return new ProjectSettings(newTick, groupsMode);
    }

    /**
     * @param newGroupsMode how the groups run relative to each other
     * @return these settings with another groups mode
     */
    public ProjectSettings withGroupsMode(OutputMode newGroupsMode) {
        return new ProjectSettings(tick, newGroupsMode);
    }

    /**
     * Returns the default project settings.
     *
     * @return default settings
     */
    public static ProjectSettings defaults() {
        return new ProjectSettings(TickSettings.defaults());
    }

    /**
     * Parses project settings leniently, used when loading files and persisted state:
     * a missing or invalid section falls back to the defaults instead of failing the load.
     * A missing or unknown groups mode (projects saved before it existed) means parallel.
     *
     * @param raw the raw {@code settings} value (may be null)
     * @return the parsed settings, or the defaults
     */
    @SuppressWarnings("unchecked")
    public static ProjectSettings fromPayload(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return defaults();
        }
        OutputMode groupsMode = OutputMode.fromValue(map.get(GROUPS_MODE) instanceof String text ? text : null);
        if (!(map.get("tick") instanceof Map<?, ?> tickMap)) {
            return defaults().withGroupsMode(groupsMode);
        }
        try {
            return new ProjectSettings(TickSettings.fromPayload((Map<String, Object>) tickMap), groupsMode);
        } catch (IllegalArgumentException e) {
            logger.warn("Invalid tick settings, using defaults: {}", e.getMessage());
            return defaults().withGroupsMode(groupsMode);
        }
    }

    /**
     * Serializes the settings for the bridge and project files.
     *
     * @return map with the {@code tick} section and the {@code groupsMode}
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tick", tick.toPayload());
        payload.put(GROUPS_MODE, groupsMode.wireValue());
        return payload;
    }
}
