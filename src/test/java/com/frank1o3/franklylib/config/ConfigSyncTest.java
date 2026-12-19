package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ConfigSyncTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void snapshotsOnlyExplicitlySynchronizedFieldsRecursively() {
        FranklyConfigHolder<SyncConfig> holder = createHolder("snapshot.json");
        try {
            JsonObject snapshot = holder.synchronizedSnapshot();

            assertEquals(5, snapshot.get("serverValue").getAsInt());
            assertFalse(snapshot.has("localValue"));
            assertEquals(1, snapshot.getAsJsonObject("nested").get("sharedValue").getAsInt());
            assertFalse(snapshot.getAsJsonObject("nested").has("localNestedValue"));
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void receivedSnapshotIsFilteredValidatedAndNeverMutatesOrPersistsTheHolder() {
        FranklyConfigHolder<SyncConfig> holder = createHolder("receive.json");
        try {
            JsonObject snapshot = new JsonObject();
            snapshot.addProperty("serverValue", 7);
            snapshot.addProperty("localValue", "untrusted");
            JsonObject nested = new JsonObject();
            nested.addProperty("sharedValue", 8);
            nested.addProperty("localNestedValue", "untrusted");
            snapshot.add("nested", nested);

            ConfigValidationResult<SyncConfig> result = holder.validateSynchronizedSnapshot(snapshot);

            assertTrue(result.isValid());
            assertEquals(7, result.value().serverValue);
            assertEquals("client", result.value().localValue);
            assertEquals(8, result.value().nested.sharedValue);
            assertEquals("nested-local", result.value().nested.localNestedValue);
            assertEquals(5, holder.get().serverValue);
            assertEquals(1, holder.get().nested.sharedValue);
            assertFalse(holder.isDirty());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void receivedSnapshotAppliesValidationWithoutCommittingCorrections() {
        FranklyConfigHolder<SyncConfig> holder = createHolder("validation.json");
        try {
            JsonObject snapshot = new JsonObject();
            snapshot.addProperty("serverValue", 20);

            ConfigValidationResult<SyncConfig> result = holder.validateSynchronizedSnapshot(snapshot);

            assertTrue(result.isValid());
            assertEquals(10, result.value().serverValue);
            assertTrue(result.hasCorrections());
            assertEquals(5, holder.get().serverValue);
            assertFalse(holder.isDirty());
        } finally {
            holder.flushAndClose();
        }
    }

    private FranklyConfigHolder<SyncConfig> createHolder(String fileName) {
        Path path = temporaryFolder.getRoot().toPath().resolve(fileName);
        return FranklyConfigHolder.builder(SyncConfig.class, SyncConfig::new)
                .path(path)
                .scope(ConfigScope.SERVER)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
    }

    public static final class SyncConfig {
        @ConfigEntry(sync = true)
        @Range(min = 0, max = 10)
        public int serverValue = 5;

        @ConfigEntry
        public String localValue = "client";

        @ConfigEntry
        public NestedConfig nested = new NestedConfig();
    }

    public static final class NestedConfig {
        @ConfigEntry(sync = true)
        public int sharedValue = 1;

        @ConfigEntry
        public String localNestedValue = "nested-local";
    }
}
