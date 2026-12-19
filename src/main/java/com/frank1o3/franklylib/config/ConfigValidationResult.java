package com.frank1o3.franklylib.config;

import java.util.List;
import java.util.Objects;

/** The validated configuration value together with any corrections or violations. */
public final class ConfigValidationResult<T> {

    private final T value;
    private final List<ConfigValidationIssue> issues;

    public ConfigValidationResult(T value, List<ConfigValidationIssue> issues) {
        this.value = value;
        this.issues = List.copyOf(Objects.requireNonNull(issues, "issues"));
    }

    public static <T> ConfigValidationResult<T> valid(T value) {
        return new ConfigValidationResult<>(value, List.of());
    }

    public static <T> ConfigValidationResult<T> rejected(T value, String field, Object invalidValue,
            String message) {
        return issue(value, field, invalidValue, message, ConfigValidationIssue.Action.REJECTED, null);
    }

    public static <T> ConfigValidationResult<T> normalized(T value, String field, Object invalidValue,
            Object normalizedValue, String message) {
        return issue(value, field, invalidValue, message, ConfigValidationIssue.Action.NORMALIZED, normalizedValue);
    }

    public static <T> ConfigValidationResult<T> issue(T value, String field, Object invalidValue, String message,
            ConfigValidationIssue.Action action, Object correctedValue) {
        return new ConfigValidationResult<>(value,
                List.of(new ConfigValidationIssue(field, invalidValue, message, action, correctedValue)));
    }

    public T value() {
        return value;
    }

    public List<ConfigValidationIssue> issues() {
        return issues;
    }

    /** False when an issue was rejected or had to restore a previous value. */
    public boolean isValid() {
        return issues.stream().noneMatch(issue -> issue.action() == ConfigValidationIssue.Action.REJECTED
                || issue.action() == ConfigValidationIssue.Action.RESTORED_PREVIOUS);
    }

    public boolean hasIssues() {
        return !issues.isEmpty();
    }

    public boolean hasCorrections() {
        return issues.stream().anyMatch(issue -> issue.action() == ConfigValidationIssue.Action.CLAMPED
                || issue.action() == ConfigValidationIssue.Action.NORMALIZED
                || issue.action() == ConfigValidationIssue.Action.RESTORED_PREVIOUS
                || issue.action() == ConfigValidationIssue.Action.DEFAULTED);
    }
}
