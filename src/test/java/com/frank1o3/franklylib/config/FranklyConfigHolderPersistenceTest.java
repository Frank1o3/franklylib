package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class FranklyConfigHolderPersistenceTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void asyncSavePersistsSnapshotAndClearsDirtyRevision() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        FranklyConfigHolder<TestConfig> holder = newHolder(path);
        try {
            holder.update(config -> {
                config.value = 2;
                return config;
            });

            holder.saveAsync().get(5, TimeUnit.SECONDS);

            assertFalse(holder.isDirty());
            assertEquals(holder.currentRevision(), holder.persistedRevision());
            assertEquals(2, readValue(path));
            assertNotNull(holder.lastSuccessfulSave());
            assertNull(holder.lastPersistenceError());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void failedAsyncSaveLeavesConfigDirtyAndReportsFailure() throws Exception {
        Path directory = temporaryFolder.getRoot().toPath().resolve("blocked");
        Path path = directory.resolve("config.json");
        FranklyConfigHolder<TestConfig> holder = newHolder(path);
        try {
            Files.delete(path);
            Files.delete(directory);
            Files.writeString(directory, "not a directory");
            holder.update(config -> {
                config.value = 2;
                return config;
            });

            try {
                holder.saveAsync().get(5, TimeUnit.SECONDS);
            } catch (ExecutionException expected) {
                assertTrue(expected.getCause() instanceof IOException);
            }

            assertTrue(holder.isDirty());
            assertFalse(holder.isSavePending());
            assertTrue(holder.lastPersistenceError() instanceof IOException);
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void contentChangeIsDetectedEvenWhenTimestampIsUnchanged() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        FranklyConfigHolder<TestConfig> holder = newHolder(path);
        try {
            FileTime originalTimestamp = Files.getLastModifiedTime(path);
            Files.writeString(path, "{\"value\": 7}");
            Files.setLastModifiedTime(path, originalTimestamp);

            holder.checkForExternalChanges();

            assertEquals(7, holder.get().value);
            assertFalse(holder.isDirty());
            assertNotNull(holder.lastSuccessfulExternalReload());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void forceReloadDiscardsUnsavedChanges() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        FranklyConfigHolder<TestConfig> holder = newHolder(path);
        try {
            holder.update(config -> {
                config.value = 2;
                return config;
            });
            Files.writeString(path, "{\"value\": 3}");

            holder.forceReload();

            assertEquals(3, holder.get().value);
            assertFalse(holder.isDirty());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void newerQueuedRevisionWinsOverOlderSnapshot() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        FranklyConfigHolder<TestConfig> holder = newHolder(path);
        try {
            holder.update(config -> {
                config.value = 2;
                return config;
            });
            var firstSave = holder.saveAsync();
            holder.update(config -> {
                config.value = 3;
                return config;
            });
            var secondSave = holder.saveAsync();

            firstSave.get(5, TimeUnit.SECONDS);
            secondSave.get(5, TimeUnit.SECONDS);

            assertEquals(3, readValue(path));
            assertFalse(holder.isDirty());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void saveCallbacksUseConfiguredExecutor() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        List<Runnable> callbacks = new ArrayList<>();
        FranklyConfigHolder<TestConfig> holder = FranklyConfigHolder.builder(TestConfig.class, TestConfig::new)
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .callbackExecutor(callbacks::add)
                .build();
        AtomicBoolean callbackRan = new AtomicBoolean();
        holder.onSave(config -> callbackRan.set(true));
        try {
            holder.update(config -> {
                config.value = 2;
                return config;
            });

            holder.save();

            assertFalse(callbackRan.get());
            assertEquals(1, callbacks.size());
            callbacks.remove(0).run();
            assertTrue(callbackRan.get());
        } finally {
            holder.flushAndClose();
        }
    }

    private static FranklyConfigHolder<TestConfig> newHolder(Path path) {
        return FranklyConfigHolder.builder(TestConfig.class, TestConfig::new)
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
    }

    private static int readValue(Path path) throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        return json.get("value").getAsInt();
    }

    public static final class TestConfig {
        @ConfigEntry
        public int value = 1;
    }
}
