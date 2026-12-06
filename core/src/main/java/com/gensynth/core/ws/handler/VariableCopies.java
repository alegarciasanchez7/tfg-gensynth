package com.gensynth.core.ws.handler;

import com.gensynth.core.model.Variable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Copies the variables of a cloned flow or group. References between the copied variables (such
 * as the list a variable takes its values from) point to the copies, not to the originals.
 */
final class VariableCopies {

    private VariableCopies() {
    }

    /**
     * Adds a copy of each variable, in the given flow and group, to the variables.
     *
     * @param variables  every variable by id; the copies are added to it
     * @param flowOfCopy each variable to copy with the flow of its copy (null for a GROUP variable)
     * @param newGroupId group of the copies
     */
    static void copy(Map<String, Variable> variables, Map<Variable, String> flowOfCopy, String newGroupId) {
        Map<String, String> newIds = new HashMap<>();
        for (Variable variable : flowOfCopy.keySet()) {
            newIds.put(variable.getId(), UUID.randomUUID().toString());
        }
        for (Map.Entry<Variable, String> entry : flowOfCopy.entrySet()) {
            Variable variable = entry.getKey();
            String newId = newIds.get(variable.getId());
            variables.put(newId, new Variable(
                newId,
                variable.getName(),
                variable.getScope(),
                variable.getType(),
                variable.getDefaultValue(),
                withNewIds(variable.getConfig(), newIds),
                entry.getValue(),
                newGroupId
            ));
        }
    }

    /** A deep copy of the configuration in which every id of a copied variable is its copy's id. */
    private static Map<String, Object> withNewIds(Map<String, Object> config, Map<String, String> newIds) {
        Map<String, Object> copy = new LinkedHashMap<>();
        config.forEach((key, value) -> copy.put(key, valueWithNewIds(value, newIds)));
        return copy;
    }

    private static Object valueWithNewIds(Object value, Map<String, String> newIds) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> copy.put(key, valueWithNewIds(item, newIds)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(valueWithNewIds(item, newIds));
            }
            return copy;
        }
        if (value instanceof String text) {
            return newIds.getOrDefault(text, text);
        }
        return value;
    }
}
