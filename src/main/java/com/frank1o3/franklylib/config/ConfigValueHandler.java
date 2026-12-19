package com.frank1o3.franklylib.config;

import com.google.gson.JsonElement;

/**
 * Converts one config value type to/from JSON and applies its constraints.
 * FranklyLib registers handlers for common types out of the box (see
 * {@link ConfigValueHandlers}); a mod using a type this doesn't know about
 * registers its own with {@link ConfigValueHandlers#register} — this is the
 * escape hatch that makes the config engine usable for arbitrary data, not
 * just what FranklyLib itself anticipated.
 *
 * @param <T> the boxed value type this handler reads/writes (e.g.
 *            {@code Double} for both {@code double} and {@code Double}
 *            fields — reflection already boxes primitives).
 */
public interface ConfigValueHandler<T> {

    JsonElement toJson(T value);

    /**
     * Parses a JSON value into {@code T}.
     *
     * @throws ConfigValueException if {@code json} isn't a valid {@code T} —
     *                               the caller catches this per-entry and
     *                               falls back to the previous value.
     */
    T fromJson(JsonElement json);

    /**
     * Parses a value while allowing recursive handlers to preserve previous
     * elements when a nested value is absent. Existing custom handlers can
     * keep implementing {@link #fromJson(JsonElement)} only.
     */
    default T fromJson(JsonElement json, T fallback) {
        return fromJson(json);
    }

    /**
     * Applies this entry's constraints (e.g. {@link Range}) to {@code value}.
     * Handlers that don't have a relevant constraint just return
     * {@code value} unchanged.
     */
    T clamp(T value, ConfigFieldEntry entry);
}
