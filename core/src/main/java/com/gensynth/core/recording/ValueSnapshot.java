package com.gensynth.core.recording;

import com.gensynth.core.model.Variable;

import java.lang.reflect.Array;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Takes the value of each variable of a message out of the template context, as plain JSON values.
 *
 * The template engine keeps each generated value under the variable id and name, next to helper
 * entries (generators, {@code <id>_config}); only the real variables are kept, by name. Dates and
 * times become ISO-8601 text, maps and lists keep their shape, and any other object its text.
 */
public final class ValueSnapshot {

    private ValueSnapshot() {
    }

    /**
     * @param context   the context the template was evaluated with
     * @param variables every variable of the project, by id
     * @return the value of each generated variable, by variable name, in a stable order
     */
    public static Map<String, Object> of(Map<String, Object> context, Map<String, Variable> variables) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (context == null || context.isEmpty()) {
            return values;
        }
        for (Variable variable : variables.values()) {
            if (variable.getId() != null && variable.getName() != null && context.containsKey(variable.getId())) {
                values.put(variable.getName(), plain(context.get(variable.getId())));
            }
        }
        return values;
    }

    /**
     * @param value a generated value
     * @return the same value made of JSON types only
     */
    static Object plain(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof TemporalAccessor || value instanceof Date || value instanceof Enum<?> || value instanceof Character) {
            return value instanceof Date date ? date.toInstant().toString() : value.toString();
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> copy.put(String.valueOf(k), plain(v)));
            return copy;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> copy = new ArrayList<>(collection.size());
            collection.forEach(item -> copy.add(plain(item)));
            return copy;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> copy = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                copy.add(plain(Array.get(value, i)));
            }
            return copy;
        }
        return value.toString();
    }
}
