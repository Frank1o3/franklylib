package com.frank1o3.franklylib.config;

/** Thrown when a programmatic config update contains values rejected by validation. */
public final class ConfigValidationException extends IllegalArgumentException {

    private final ConfigValidationResult<?> result;

    public ConfigValidationException(ConfigValidationResult<?> result) {
        super(messageFor(result));
        this.result = result;
    }

    public ConfigValidationResult<?> result() {
        return result;
    }

    private static String messageFor(ConfigValidationResult<?> result) {
        if (result == null || result.issues().isEmpty()) {
            return "Configuration validation failed";
        }
        return "Configuration validation failed: "
                + result.issues().stream().map(ConfigValidationIssue::message).reduce((a, b) -> a + "; " + b)
                        .orElse("invalid configuration");
    }
}
