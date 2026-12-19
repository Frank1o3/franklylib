package com.frank1o3.franklylib.config;

/**
 * Validates or normalizes a complete configuration, including cross-field
 * rules. Holder validators run on defaults, file loads, external reloads and
 * programmatic updates.
 */
@FunctionalInterface
public interface ConfigValidator<T> {

    ConfigValidationResult<T> validate(T config);
}
