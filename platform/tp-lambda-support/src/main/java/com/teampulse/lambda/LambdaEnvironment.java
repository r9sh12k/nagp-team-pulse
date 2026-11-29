package com.teampulse.lambda;

import java.util.Map;
import java.util.Objects;

/**
 * Typed access to a function's environment variables (configuration is set by Terraform, never baked
 * into the package, ADR-024). Missing required variables fail the function at init, which surfaces
 * as a deployment failure instead of a runtime surprise.
 */
public final class LambdaEnvironment {

    private final Map<String, String> variables;

    public LambdaEnvironment(Map<String, String> variables) {
        this.variables = Objects.requireNonNull(variables, "variables");
    }

    /** The process environment. */
    public static LambdaEnvironment system() {
        return new LambdaEnvironment(System.getenv());
    }

    /**
     * @throws IllegalStateException if the variable is missing or blank
     */
    public String require(String name) {
        String value = variables.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required environment variable " + name);
        }
        return value;
    }

    public String getOrDefault(String name, String defaultValue) {
        String value = variables.get(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    public int intOrDefault(String name, int defaultValue) {
        String value = variables.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Environment variable " + name + " must be an integer", ex);
        }
    }
}
