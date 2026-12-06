package com.gensynth.core.flow.variables;

/**
 * Thrown when a variable reads a variable that is not among the ones it can use: deleted, or out
 * of its reach (for example a list of another group).
 */
public class MissingDependencyException extends IllegalArgumentException {
    private final String variable;
    private final String dependency;

    /**
     * @param variable   key (name or id) of the variable that reads the missing one
     * @param dependency key (name or id) of the variable it reads
     * @param message    the description of the problem
     */
    public MissingDependencyException(String variable, String dependency, String message) {
        super(message);
        this.variable = variable;
        this.dependency = dependency;
    }

    /** @return key (name or id) of the variable that reads the missing one */
    public String getVariable() { return variable; }

    /** @return key (name or id) of the variable it reads */
    public String getDependency() { return dependency; }
}
