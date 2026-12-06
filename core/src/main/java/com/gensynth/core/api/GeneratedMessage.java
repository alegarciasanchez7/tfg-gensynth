package com.gensynth.core.api;

import java.util.Map;

/**
 * A message generated from a flow template.
 *
 * @param text   the text to send
 * @param values the value of each variable the template used, by variable name; empty unless a
 *               recording is running (only a recording needs them)
 */
public record GeneratedMessage(String text, Map<String, Object> values) {

    /**
     * Normalises missing values to an empty map.
     */
    public GeneratedMessage {
        values = values == null ? Map.of() : values;
    }

    /**
     * @param text the text to send
     * @return a message without variable values
     */
    public static GeneratedMessage of(String text) {
        return new GeneratedMessage(text, Map.of());
    }
}
