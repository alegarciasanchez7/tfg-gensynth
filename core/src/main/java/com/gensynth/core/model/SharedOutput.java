package com.gensynth.core.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * An output: a connector set up once, with a name, that flows send through; several flows of any group can send
 * to instead of using a connector of their own (for example one file or one RabbitMQ queue for
 * the messages of several devices). It is saved with the project; while flows that use it run,
 * the Core keeps one connector session open for all of them.
 */
public class SharedOutput {

    private final String id;
    private String name;
    private String technology;
    private final Map<String, Object> connectorConfig = new LinkedHashMap<>();

    /**
     * @param id              unique identifier
     * @param name            name shown to the user (unique in the project)
     * @param technology      plugin id of the connector, e.g. {@code file} or {@code rabbitmq}
     * @param connectorConfig values of the connector fields; may be null
     */
    public SharedOutput(String id, String name, String technology, Map<String, Object> connectorConfig) {
        this.id = Objects.requireNonNull(id, "id cannot be null");
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.technology = Objects.requireNonNull(technology, "technology cannot be null");
        setConnectorConfig(connectorConfig);
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getTechnology() {
        return technology;
    }

    /**
     * @return a copy of the values of the connector fields
     */
    public Map<String, Object> getConnectorConfig() {
        return new LinkedHashMap<>(connectorConfig);
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
    }

    public void setTechnology(String technology) {
        this.technology = Objects.requireNonNull(technology, "technology cannot be null");
    }

    /**
     * @param config new values of the connector fields; null clears them
     */
    public void setConnectorConfig(Map<String, Object> config) {
        connectorConfig.clear();
        if (config != null) {
            connectorConfig.putAll(config);
        }
    }

    /**
     * @return the output as sent to the UI and saved in project files
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", id);
        payload.put("name", name);
        payload.put("technology", technology);
        payload.put("connectorConfig", new LinkedHashMap<>(connectorConfig));
        return payload;
    }

    /**
     * Reads an output saved in a project file or in the autosaved state.
     *
     * @param payload the saved output
     * @return the output
     * @throws IllegalArgumentException if it has no id, name or technology
     */
    @SuppressWarnings("unchecked")
    public static SharedOutput fromPayload(Map<String, Object> payload) {
        Object id = payload.get("id");
        Object name = payload.get("name");
        Object technology = payload.get("technology");
        if (!(id instanceof String) || !(name instanceof String) || !(technology instanceof String)) {
            throw new IllegalArgumentException("An output needs an id, a name and a technology");
        }
        Object config = payload.get("connectorConfig");
        return new SharedOutput((String) id, (String) name, (String) technology,
            config instanceof Map<?, ?> map ? (Map<String, Object>) map : null);
    }
}
