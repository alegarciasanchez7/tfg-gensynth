package com.gensynth.core.flow.variables;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Resolves variable generation order using topological sort (DFS with cycle detection).
 * Throws CyclicDependencyException if a circular dependency is found.
 */
public class DependencyResolver {

    private enum Color { WHITE, GRAY, BLACK }

    /**
     * Returns the topological order of variable identifiers.
     * @param configs map of variableId -> VariableConfiguration
     * @return ordered list of variable identifiers (dependencies first)
     * @throws CyclicDependencyException if a cycle is detected
     * @throws MissingDependencyException if a variable references a nonexistent target
     */
    public List<String> resolve(Map<String, VariableConfiguration> configs) throws CyclicDependencyException {
        return resolve(configs, UnaryOperator.identity());
    }

    /**
     * Returns the topological order of variable identifiers, naming the variables of the errors
     * with the given labels (e.g. their names when the keys are ids).
     * @param configs map of variableId -> VariableConfiguration
     * @param label   the text shown for a key in error messages and in the cycle
     * @return ordered list of variable identifiers (dependencies first)
     * @throws CyclicDependencyException if a cycle is detected; its cycle holds the labels
     * @throws MissingDependencyException if a variable references a nonexistent target
     */
    public List<String> resolve(Map<String, VariableConfiguration> configs, UnaryOperator<String> label)
            throws CyclicDependencyException {
        List<String> result = new ArrayList<>();
        Map<String, Color> color = new HashMap<>();
        for (String id : configs.keySet()) {
            color.put(id, Color.WHITE);
        }

        Deque<String> path = new ArrayDeque<>();
        for (String id : configs.keySet()) {
            if (color.get(id) == Color.WHITE) {
                visit(id, configs, color, result, path, label);
            }
        }
        return result;
    }

    private void visit(String id, Map<String, VariableConfiguration> configs,
                       Map<String, Color> color, List<String> result,
                       Deque<String> path, UnaryOperator<String> label) throws CyclicDependencyException {
        color.put(id, Color.GRAY);
        path.addLast(id);

        VariableConfiguration config = configs.get(id);
        if (config != null) {
            for (String dep : config.getDependencies()) {
                visitDependency(id, dep, configs, color, result, path, label);
            }
        }

        color.put(id, Color.BLACK);
        path.removeLast();
        result.add(id);
    }

    private void visitDependency(String id, String dep, Map<String, VariableConfiguration> configs,
                                 Map<String, Color> color, List<String> result,
                                 Deque<String> path, UnaryOperator<String> label) throws CyclicDependencyException {
        if (!configs.containsKey(dep)) {
            throw new MissingDependencyException(id, dep,
                "Variable '" + label.apply(id) + "' references a nonexistent variable '" + label.apply(dep) + "'");
        }
        Color depColor = color.get(dep);
        if (depColor == Color.GRAY) {
            throw cycleException(dep, path, label);
        }
        if (depColor == Color.WHITE) {
            visit(dep, configs, color, result, path, label);
        }
    }

    /** The dependency is still on the path being visited: the cycle runs from it to the end of the path. */
    private static CyclicDependencyException cycleException(String dep, Deque<String> path, UnaryOperator<String> label) {
        List<String> cycle = new ArrayList<>();
        boolean foundStart = false;
        for (String node : path) {
            if (node.equals(dep)) {
                foundStart = true;
            }
            if (foundStart) {
                cycle.add(label.apply(node));
            }
        }
        cycle.add(label.apply(dep)); // complete the cycle loop visually
        return new CyclicDependencyException("Circular dependency detected: " + String.join(" -> ", cycle), cycle);
    }
}
