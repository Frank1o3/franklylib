package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class FranklyConfigMigrationTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void appliesMigrationChainBacksUpOriginalAndPersistsCurrentVersion() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        String original = "{\"oldAmount\": 7}";
        Files.writeString(path, original);

        FranklyConfigHolder<CurrentConfig> holder = FranklyConfigHolder
                .builder(CurrentConfig.class, CurrentConfig::new)
                .path(path)
                .schemaVersion(2)
                .migration(new ConfigMigration() {
                    @Override public int fromVersion() { return 0; }
                    @Override public int toVersion() { return 1; }

                    @Override
                    public JsonObject migrate(JsonObject previous) {
                        previous.add("amount", previous.remove("oldAmount"));
                        return previous;
                    }
                })
                .migration(new ConfigMigration() {
                    @Override public int fromVersion() { return 1; }
                    @Override public int toVersion() { return 2; }

                    @Override
                    public JsonObject migrate(JsonObject previous) {
                        JsonObject nested = new JsonObject();
                        nested.add("amount", previous.remove("amount"));
                        previous.add("settings", nested);
                        return previous;
                    }
                })
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            assertEquals(7, holder.get().settings.amount);
            assertEquals(2, holder.schemaVersion());
            assertFalse(holder.isMigrationPending());
            assertNotNull(holder.lastMigration());
            assertEquals(0, holder.lastMigration().fromVersion());
            assertEquals(2, holder.lastMigration().toVersion());
            assertEquals(original, Files.readString(holder.lastMigration().backupPath()));

            JsonObject saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            assertEquals(2, saved.get(FranklyConfigHolder.SCHEMA_VERSION_FIELD).getAsInt());
            assertEquals(7, saved.getAsJsonObject("settings").get("amount").getAsInt());
            assertFalse(saved.has("oldAmount"));
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void missingMigrationFailsWithoutChangingTheConfigFile() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("missing.json");
        String original = "{\"_franklylib_schema_version\": 1, \"value\": 4}";
        Files.writeString(path, original);

        ConfigMigrationException exception = assertThrows(ConfigMigrationException.class,
                () -> newHolder(path, 2));

        assertTrue(exception.getMessage().contains("No config migration"));
        assertEquals(original, Files.readString(path));
        assertTrue(Files.notExists(path.resolveSibling("missing.json.pre-v1.bak")));
    }

    @Test
    public void newerFileVersionIsRefusedAndNeverOverwritten() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("future.json");
        String original = "{\"_franklylib_schema_version\": 3, \"value\": 4}";
        Files.writeString(path, original);

        ConfigMigrationException exception = assertThrows(ConfigMigrationException.class,
                () -> newHolder(path, 2));

        assertTrue(exception.isForwardVersion());
        assertEquals(3, exception.fileVersion());
        assertEquals(original, Files.readString(path));
    }

    @Test
    public void failedMigrationKeepsOriginalAndLeavesBackup() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("failed.json");
        String original = "{\"value\": 4}";
        Files.writeString(path, original);

        ConfigMigrationException exception = assertThrows(ConfigMigrationException.class,
                () -> FranklyConfigHolder.builder(VersionZeroConfig.class, VersionZeroConfig::new)
                        .path(path)
                        .schemaVersion(1)
                        .migration(new ConfigMigration() {
                            @Override public int fromVersion() { return 0; }
                            @Override public int toVersion() { return 1; }
                            @Override public JsonObject migrate(JsonObject previous) {
                                throw new IllegalStateException("migration failed");
                            }
                        })
                        .build());

        assertTrue(exception.getMessage().contains("migration"));
        assertEquals(original, Files.readString(path));
        assertTrue(Files.exists(path.resolveSibling("failed.json.pre-v0.bak")));
    }

    @Test
    public void saveRefusesToOverwriteAFileThatBecameNewer() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("external-future.json");
        FranklyConfigHolder<VersionZeroConfig> holder = newHolder(path, 1);
        Files.writeString(path, "{\"_franklylib_schema_version\": 2, \"value\": 9}");
        holder.update(config -> {
            config.value = 6;
            return config;
        });

        ConfigMigrationException exception = assertThrows(ConfigMigrationException.class, holder::flushAndClose);

        assertTrue(exception.isForwardVersion());
        assertEquals(9, JsonParser.parseString(Files.readString(path)).getAsJsonObject().get("value").getAsInt());
    }

    private FranklyConfigHolder<VersionZeroConfig> newHolder(Path path, int version) {
        return FranklyConfigHolder.builder(VersionZeroConfig.class, VersionZeroConfig::new)
                .path(path)
                .schemaVersion(version)
                .migration(identityMigration(0, version))
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
    }

    private static ConfigMigration identityMigration(int fromVersion, int toVersion) {
        return new ConfigMigration() {
            @Override public int fromVersion() { return fromVersion; }
            @Override public int toVersion() { return toVersion; }
            @Override public JsonObject migrate(JsonObject previous) { return previous; }
        };
    }

    public static final class VersionZeroConfig {
        @ConfigEntry public int value = 1;
    }

    public static final class CurrentConfig {
        @ConfigEntry public Settings settings = new Settings();
    }

    public static final class Settings {
        @ConfigEntry public int amount = 0;
    }
}
