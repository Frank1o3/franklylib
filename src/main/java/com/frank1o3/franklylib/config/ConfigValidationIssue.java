package com.frank1o3.franklylib.config;

import java.util.Objects;

/** Describes one invalid value and how validation handled it. */
public record ConfigValidationIssue(
        String field,
        Object invalidValue,
        String message,
        Action action,
        Object correctedValue) {

    public ConfigValidationIssue {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(action, "action");
    }

    public enum Action {
        CLAMPED,
        NORMALIZED,
        RESTORED_PREVIOUS,
        DEFAULTED,
        REJECTED
    }
}
