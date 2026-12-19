package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;

/** Converts a config JSON object from one schema version to a later version. */
public interface ConfigMigration {

    int fromVersion();

    int toVersion();

    JsonObject migrate(JsonObject previous);
}
