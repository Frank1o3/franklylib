package com.frank1o3.franklylib.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Wraps a plain {@code @ConfigEntry}-annotated object (mutable POJO or
 * record — see {@link ConfigEntry}) with dirty-tracked autosave and safe
 * hot-reload, backed by a single JSON file on disk.
 *
 * <p>
 * <b>Usage</b>
 * <pre>{@code
 * FranklyConfigHolder<MyConfig> config = FranklyConfigHolder.builder(MyConfig.class, MyConfig::new)
 *         .path(FabricLoader.getInstance().getConfigDir().resolve("mymod.json"))
 *         .autosaveTicks(6000)   // ~5 minutes at 20 tps
 *         .build();
 *
 * // read
 * double max = config.get().maxScaleLimit;
 *
 * // write (mutable POJO or record — same call either way)
 * config.update(cfg -> { cfg.maxScaleLimit = 8.0; return cfg; });
 *
 * // once per tick from your own tick event:
 * config.tick();
 *
 * // on shutdown:
 * config.flushAndClose();
 * }</pre>
 *
 * <p>
 * <b>Dirty vs. stale.</b> "Dirty" means the in-memory revision has not been
 * successfully written. "Stale" means the file content changed since we last
 * read or wrote it. Dirty state and pending writes win over an external edit;
 * a forced reload explicitly invalidates queued writes before re-reading.
 *
 * <p>
 * <b>Load-time and reload-time validation is per-field, not all-or-nothing.</b>
 * A field with a missing or wrong-typed JSON value falls back to its
 * previous/default value with a logged warning; only a completely unparsable
 * file aborts the load and leaves the in-memory state untouched.
 */
public final class FranklyConfigHolder<T> {

    private static final Logger LOGGER = LoggerFactory.getLogger("franklylib/config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String SCHEMA_VERSION_FIELD = "_franklylib_schema_version";

    private final Class<T> type;
    private final ConfigSchema schema;
    private final Path path;
    private final Supplier<T> defaultFactory;
    private final ConfigScope scope;
    private final int schemaVersion;
    private final Map<Integer, ConfigMigration> migrations;
    private final int autosaveIntervalTicks;
    private final int staleCheckIntervalTicks;

    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Object diskWriteLock = new Object();
    private final AtomicLong revision = new AtomicLong();
    private final AtomicLong persistedRevision = new AtomicLong();
    private final AtomicLong saveGeneration = new AtomicLong();
    private final ExecutorService ioExecutor;
    private final Executor callbackExecutor;
    private final List<ConfigValidator<T>> validators;
    private final Map<Long, CompletableFuture<Void>> pendingSaves = new HashMap<>();

    private final List<Consumer<T>> reloadListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<T>> saveListeners = new CopyOnWriteArrayList<>();

    private volatile T current;
    private volatile String lastKnownFileHash;
    private volatile Throwable lastPersistenceError;
    private volatile ConfigValidationResult<T> lastValidationResult;
    private volatile ConfigMigrationStatus lastMigration;
    private volatile boolean migrationPending;
    private volatile Instant lastSuccessfulSave;
    private volatile Instant lastSuccessfulExternalReload;
    private int ticksUntilAutosave;
    private int ticksUntilStaleCheck;

    private FranklyConfigHolder(Class<T> type, ConfigSchema schema, Path path, Supplier<T> defaultFactory,
            int autosaveIntervalTicks, int staleCheckIntervalTicks, Executor callbackExecutor,
            List<ConfigValidator<T>> validators, ConfigScope scope, int schemaVersion,
            Map<Integer, ConfigMigration> migrations) {
        this.type = type;
        this.schema = schema;
        this.path = path;
        this.defaultFactory = defaultFactory;
        this.scope = scope;
        this.schemaVersion = schemaVersion;
        this.migrations = Map.copyOf(migrations);
        this.autosaveIntervalTicks = autosaveIntervalTicks;
        this.staleCheckIntervalTicks = staleCheckIntervalTicks;
        this.callbackExecutor = callbackExecutor;
        this.validators = List.copyOf(validators);
        this.ticksUntilAutosave = autosaveIntervalTicks;
        this.ticksUntilStaleCheck = staleCheckIntervalTicks;
        loadInitial();
        this.ioExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "frankly-config-" + schema.type().getSimpleName());
            t.setDaemon(true);
            return t;
        });
    }

    // -------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------

    /** The current in-memory config instance. Do not cache this across a {@link #update} call. */
    public T get() {
        return current;
    }

    /**
     * Applies {@code updater} to the current instance and marks the holder
     * dirty. For a mutable POJO, mutate the fields on the argument and
     * return it (same reference). For a record, build and return a new
     * instance. Constraints are checked before commit; a rejected update is
     * rolled back and throws {@link ConfigValidationException}.
     */
    public synchronized T update(UnaryOperator<T> updater) {
        if (closed.get()) {
            throw new IllegalStateException("Cannot update a closed config holder");
        }
        T previousReference = current;
        JsonObject previousJson = schema.serialize(previousReference);
        T previousSnapshot = copyConfig(previousJson);
        T candidate;
        ConfigValidationResult<T> validation;
        try {
            candidate = updater.apply(previousReference);
            if (candidate == null || !type.isInstance(candidate)) {
                throw new IllegalArgumentException("Config updater must return an instance of " + type.getTypeName());
            }
            validation = validateCandidate(candidate, previousSnapshot);
        } catch (RuntimeException | Error failure) {
            current = restoreSnapshot(previousJson, previousReference);
            throw failure;
        }
        lastValidationResult = validation;
        if (!validation.isValid()) {
            current = restoreSnapshot(previousJson, previousReference);
            throw new ConfigValidationException(validation);
        }
        current = validation.value();
        revision.incrementAndGet();
        return current;
    }

    /** Starts a detached editing session for this holder. */
    public synchronized ConfigEditSession<T> beginEdit() {
        T defaults = defaultFactory.get();
        ConfigValidationResult<T> defaultValidation = validateCandidate(defaults, defaults);
        if (!defaultValidation.isValid()) {
            throw new ConfigValidationException(defaultValidation);
        }
        T baseline = copyConfig(current);
        return new ConfigEditSession<>(this, type, schema, copyConfig(baseline), baseline,
                copyConfig(defaultValidation.value()), revision.get());
    }

    synchronized ConfigValidationResult<T> validateEditDraft(T draft, T fallback) {
        ConfigValidationResult<T> result = validateCandidate(draft, fallback);
        lastValidationResult = result;
        return result;
    }

    synchronized T applyEditDraft(T draft, long baseRevision) {
        if (closed.get()) {
            throw new IllegalStateException("Cannot apply a draft to a closed config holder");
        }
        if (revision.get() != baseRevision) {
            throw new java.util.ConcurrentModificationException(
                    "Config changed while the edit session was open; discard it and reopen");
        }
        JsonObject snapshot = schema.serialize(draft);
        return update(current -> type.cast(schema.mergeFromJson(snapshot, current,
                message -> LOGGER.warn("[{}] {}", path, message))));
    }

    /** Result of the most recent validation, or {@code null} before validation has run. */
    public @Nullable ConfigValidationResult<T> lastValidationResult() {
        return lastValidationResult;
    }

    /** The schema version written to this holder's config file. */
    public int schemaVersion() {
        return schemaVersion;
    }

    /** Returns whether this schema declares any fields eligible for opt-in sync. */
    public boolean hasSynchronizedEntries() {
        return schema.hasSynchronizedEntries();
    }

    /**
     * Creates a validated JSON snapshot containing only entries marked with
     * {@link ConfigEntry#sync()}. The returned object is separate from the
     * holder and does not include persistence metadata.
     */
    public synchronized JsonObject synchronizedSnapshot() {
        T fallback = copyConfig(current);
        ConfigValidationResult<T> validation = validateCandidate(copyConfig(current), fallback);
        lastValidationResult = validation;
        if (!validation.isValid()) {
            throw new ConfigValidationException(validation);
        }
        return schema.serializeSynchronized(validation.value());
    }

    /**
     * Merges and validates a received synchronized JSON partial against a
     * copy of the current config. Non-synchronized fields are ignored; the
     * holder itself is never changed or marked dirty.
     */
    public synchronized ConfigValidationResult<T> validateSynchronizedSnapshot(JsonObject snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot cannot be null");
        }
        JsonObject filtered = schema.filterSynchronizedJson(snapshot);
        T fallback = copyConfig(current);
        ConfigValidationResult<Object> merged = schema.mergeFromJsonValidated(filtered, copyConfig(fallback),
                message -> LOGGER.warn("[{}] {}", path, message));
        ConfigValidationResult<T> validation = validateCandidate(type.cast(merged.value()), fallback);
        List<ConfigValidationIssue> issues = new ArrayList<>(merged.issues());
        issues.addAll(validation.issues());
        ConfigValidationResult<T> result = new ConfigValidationResult<>(validation.value(), issues);
        lastValidationResult = result;
        return result;
    }

    /** True when a previously read file still needs a migration or migrated save. */
    public boolean isMigrationPending() {
        return migrationPending;
    }

    /** Details of the most recently completed migration, or {@code null} if none has run. */
    public @Nullable ConfigMigrationStatus lastMigration() {
        return lastMigration;
    }

    /** True if the current in-memory revision has not been successfully written. */
    public boolean isDirty() {
        return revision.get() > persistedRevision.get();
    }

    /** Monotonically increasing revision of the current in-memory configuration. */
    public long currentRevision() {
        return revision.get();
    }

    /** Most recent revision successfully written to disk or loaded from disk. */
    public long persistedRevision() {
        return persistedRevision.get();
    }

    /** True while an asynchronous save is queued or writing. */
    public synchronized boolean isSavePending() {
        return !pendingSaves.isEmpty();
    }

    /** The most recent persistence failure, or {@code null} if the last write succeeded. */
    public @Nullable Throwable lastPersistenceError() {
        return lastPersistenceError;
    }

    /** Time of the most recent successful save, or {@code null} if none has succeeded. */
    public @Nullable Instant lastSuccessfulSave() {
        return lastSuccessfulSave;
    }

    /** Time of the most recent successful external or forced reload. */
    public @Nullable Instant lastSuccessfulExternalReload() {
        return lastSuccessfulExternalReload;
    }

    /** True after {@link #flushAndClose()} has shut down this holder. */
    public boolean isClosed() {
        return closed.get();
    }

    /** Call once per game tick (client or server) to drive autosave and stale-file checks. */
    public void tick() {
        boolean autosave = false;
        boolean checkExternalChanges = false;
        synchronized (this) {
            if (autosaveIntervalTicks > 0 && isDirty() && --ticksUntilAutosave <= 0) {
                ticksUntilAutosave = autosaveIntervalTicks;
                autosave = true;
            }
            if (staleCheckIntervalTicks > 0 && --ticksUntilStaleCheck <= 0) {
                ticksUntilStaleCheck = staleCheckIntervalTicks;
                checkExternalChanges = true;
            }
        }
        if (autosave) {
            saveIfDirty();
        }
        if (checkExternalChanges) {
            checkForExternalChanges();
        }
    }

    /** Writes to disk asynchronously if dirty; no-op otherwise. */
    public synchronized void saveIfDirty() {
        if (closed.get() || !isDirty()) {
            return;
        }
        saveAsync();
    }

    /**
     * Queues an immutable snapshot for persistence and completes when that
     * revision has been written. Failures complete the future exceptionally
     * and leave the holder dirty. A synchronous save or forced reload can
     * supersede a queued snapshot, completing its future with cancellation.
     */
    public synchronized CompletableFuture<Void> saveAsync() {
        if (closed.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Cannot save a closed config holder"));
        }
        long snapshotRevision = revision.get();
        if (snapshotRevision <= persistedRevision.get()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> pending = pendingSaves.get(snapshotRevision);
        if (pending != null) {
            return pending;
        }

        JsonObject snapshot;
        try {
            snapshot = serializeForPersistence(current);
        } catch (RuntimeException exception) {
            lastPersistenceError = exception;
            LOGGER.error("Failed to serialize config {}", path, exception);
            return CompletableFuture.failedFuture(exception);
        }

        long generation = saveGeneration.get();
        CompletableFuture<Void> result = new CompletableFuture<>();
        pendingSaves.put(snapshotRevision, result);
        try {
            ioExecutor.execute(() -> writeSnapshot(snapshot, snapshotRevision, generation, result));
        } catch (RejectedExecutionException exception) {
            pendingSaves.remove(snapshotRevision);
            lastPersistenceError = exception;
            LOGGER.error("Failed to queue config save for {}", path, exception);
            result.completeExceptionally(exception);
        }
        return result;
    }

    /**
     * Writes to disk unconditionally, on the calling thread. Intended for shutdown hooks.
     * Failures are logged and exposed by {@link #lastPersistenceError()}.
     */
    public void save() {
        T savedValue = null;
        boolean saved = false;
        synchronized (this) {
            JsonObject snapshot;
            try {
                snapshot = serializeForPersistence(current);
            } catch (RuntimeException exception) {
                lastPersistenceError = exception;
                LOGGER.error("Failed to serialize config {}", path, exception);
                throw exception;
            }
            long snapshotRevision = revision.get();
            long generation = saveGeneration.incrementAndGet();
            try {
                synchronized (diskWriteLock) {
                    writeJsonToDisk(snapshot);
                    if (generation == saveGeneration.get()) {
                        persistedRevision.accumulateAndGet(snapshotRevision, Math::max);
                        lastPersistenceError = null;
                        lastSuccessfulSave = Instant.now();
                    }
                }
                savedValue = current;
                saved = true;
            } catch (IOException exception) {
                lastPersistenceError = exception;
                LOGGER.error("Failed to write config to {}", path, exception);
            } catch (RuntimeException exception) {
                lastPersistenceError = exception;
                LOGGER.error("Failed to write config to {}", path, exception);
                throw exception;
            }
        }
        if (saved) {
            dispatchSaveListeners(savedValue);
        }
    }

    /**
     * Reloads content whose hash differs from the last read or write, unless
     * in-memory changes or a pending save would be overwritten.
     */
    public void checkForExternalChanges() {
        T reloaded;
        synchronized (this) {
            if (isDirty() || !pendingSaves.isEmpty()) {
                return;
            }
            if (!Files.exists(path)) {
                return;
            }
            String onDiskHash;
            try {
                onDiskHash = hash(Files.readAllBytes(path));
            } catch (IOException e) {
                LOGGER.warn("Could not check config file for external changes: {}", path, e);
                return;
            }
            if (onDiskHash.equals(lastKnownFileHash)) {
                return;
            }
            synchronized (diskWriteLock) {
                reloaded = reloadFromDisk();
            }
        }
        if (reloaded != null) {
            dispatchReloadListeners(reloaded);
        }
    }

    /**
     * Invalidates queued save snapshots and reloads the file, ignoring dirty
     * in-memory changes. Any write already in progress completes before reload.
     */
    public void forceReload() {
        T reloaded;
        synchronized (this) {
            saveGeneration.incrementAndGet();
            synchronized (diskWriteLock) {
                reloaded = reloadFromDisk();
            }
        }
        if (reloaded != null) {
            dispatchReloadListeners(reloaded);
        }
    }

    /** Reload callbacks run on the thread that called {@link #forceReload()} or {@link #tick()}. */
    public void onReload(Consumer<T> listener) {
        reloadListeners.add(listener);
    }

    /** Save callbacks are dispatched through the builder's callback executor. */
    public void onSave(Consumer<T> listener) {
        saveListeners.add(listener);
    }

    /** Flushes any pending changes and shuts down the background save thread. Call on mod/server shutdown. */
    public void flushAndClose() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            save();
        } finally {
            ioExecutor.shutdown();
            try {
                if (!ioExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    LOGGER.warn("Timed out waiting for config writes to stop for {}", path);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                LOGGER.warn("Interrupted while waiting for config writes to stop for {}", path, exception);
            }
        }
    }

    public ConfigSchema schema() {
        return schema;
    }

    public Path path() {
        return path;
    }

    /** The declared purpose or ownership of this holder. */
    public ConfigScope scope() {
        return scope;
    }

    private void writeSnapshot(JsonObject snapshot, long snapshotRevision, long generation,
            CompletableFuture<Void> result) {
        Throwable failure = null;
        boolean persisted = false;
        try {
            synchronized (diskWriteLock) {
                if (generation != saveGeneration.get()) {
                    throw new CancellationException("Config save was superseded");
                }
                if (snapshotRevision > persistedRevision.get()) {
                    writeJsonToDisk(snapshot);
                    if (generation != saveGeneration.get()) {
                        throw new CancellationException("Config save was superseded");
                    }
                    persistedRevision.accumulateAndGet(snapshotRevision, Math::max);
                    if (snapshotRevision >= revision.get()) {
                        lastPersistenceError = null;
                    }
                    lastSuccessfulSave = Instant.now();
                }
                persisted = true;
            }
        } catch (CancellationException exception) {
            failure = exception;
        } catch (IOException | RuntimeException exception) {
            failure = exception;
            lastPersistenceError = exception;
            LOGGER.error("Failed to write config to {}", path, exception);
        } finally {
            synchronized (this) {
                pendingSaves.remove(snapshotRevision, result);
            }
        }

        if (failure != null) {
            result.completeExceptionally(failure);
        } else {
            result.complete(null);
            if (persisted) {
                dispatchSaveListeners(current);
            }
        }

        if (failure == null && isDirty() && !closed.get()) {
            try {
                saveIfDirty();
            } catch (RuntimeException exception) {
                lastPersistenceError = exception;
                LOGGER.error("Failed to queue a newer config revision for {}", path, exception);
            }
        }
    }

    private void dispatchSaveListeners(T saved) {
        try {
            callbackExecutor.execute(() -> {
                for (Consumer<T> listener : saveListeners) {
                    try {
                        listener.accept(saved);
                    } catch (RuntimeException exception) {
                        LOGGER.error("Config save listener failed for {}", path, exception);
                    }
                }
            });
        } catch (RuntimeException exception) {
            LOGGER.error("Config save callbacks were rejected for {}", path, exception);
        }
    }

    private void dispatchReloadListeners(T reloaded) {
        for (Consumer<T> listener : reloadListeners) {
            try {
                listener.accept(reloaded);
            } catch (RuntimeException exception) {
                LOGGER.error("Config reload listener failed for {}", path, exception);
            }
        }
    }

    // -------------------------------------------------------------------
    // Load / save / reload internals
    // -------------------------------------------------------------------

    private void loadInitial() {
        T defaults = defaultFactory.get();
        ConfigValidationResult<T> defaultsValidation = validateCandidate(defaults, defaults);
        lastValidationResult = defaultsValidation;
        if (!defaultsValidation.isValid()) {
            throw new ConfigValidationException(defaultsValidation);
        }
        defaults = defaultsValidation.value();
        if (!Files.exists(path)) {
            current = defaults;
            writeToDisk(current);
            return;
        }
        T loaded = tryReadFromDisk(defaults);
        current = loaded != null ? loaded : defaults;
    }

    private @Nullable T reloadFromDisk() {
        T reloaded;
        try {
            reloaded = tryReadFromDisk(current);
        } catch (ConfigMigrationException exception) {
            lastPersistenceError = exception;
            LOGGER.error("Could not safely reload config {}: {}", path, exception.getMessage());
            return null;
        }
        if (reloaded == null) {
            return null; // unparsable file — in-memory state is untouched, error already logged
        }
        current = reloaded;
        long reloadedRevision = revision.incrementAndGet();
        persistedRevision.set(reloadedRevision);
        lastSuccessfulExternalReload = Instant.now();
        return reloaded;
    }

    /**
     * @param fallback the instance to fall back to per-field; for a reload
     *                 this is the current instance, for first load it's a
     *                 fresh default one.
     * @return the merged instance, or {@code null} if the file couldn't be
     *         parsed as JSON at all.
     */
    private @Nullable T tryReadFromDisk(T fallback) {
        byte[] contents;
        try {
            contents = Files.readAllBytes(path);
        } catch (IOException exception) {
            LOGGER.error("Could not read config file {}; keeping current in-memory config", path, exception);
            return null;
        }
        lastKnownFileHash = hash(contents);
        JsonObject root;
        try {
            root = JsonParser.parseString(new String(contents, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException exception) {
            LOGGER.error("Config file {} is not valid JSON; keeping current in-memory config", path, exception);
            return null;
        }
        MigrationRun migration = migrate(root, contents);
        T fallbackSnapshot = copyConfig(fallback);
        ConfigValidationResult<Object> mergeResult = schema.mergeFromJsonValidated(migration.root(), fallbackSnapshot,
                message -> LOGGER.warn("[{}] {}", path, message));
        T loaded = type.cast(mergeResult.value());
        ConfigValidationResult<T> validation = validateCandidate(loaded, fallbackSnapshot);
        List<ConfigValidationIssue> issues = new ArrayList<>(mergeResult.issues());
        issues.addAll(validation.issues());
        lastValidationResult = new ConfigValidationResult<>(validation.value(), issues);
        if (!validation.isValid()) {
            for (ConfigValidationIssue issue : issues) {
                LOGGER.warn("Config validation failed for {} field '{}': {}", path, issue.field(), issue.message());
            }
            migrationPending = migration.migrated();
            return fallback;
        }
        if (migration.migrated()) {
            migrationPending = true;
            try {
                writeToDisk(validation.value());
            } catch (ConfigMigrationException exception) {
                lastPersistenceError = exception;
                throw exception;
            } catch (RuntimeException exception) {
                lastPersistenceError = exception;
                throw new ConfigMigrationException("Migrated config could not be saved; backup remains at "
                        + migration.backupPath(), migration.fromVersion(), schemaVersion, exception);
            }
            lastMigration = new ConfigMigrationStatus(migration.fromVersion(), schemaVersion, migration.backupPath(),
                    Instant.now());
        }
        migrationPending = false;
        return validation.value();
    }

    private MigrationRun migrate(JsonObject root, byte[] originalContents) throws ConfigMigrationException {
        int fileVersion = readSchemaVersion(root);
        if (fileVersion > schemaVersion) {
            migrationPending = false;
            throw new ConfigMigrationException("Config file version " + fileVersion
                    + " is newer than supported version " + schemaVersion
                    + "; refusing to load or overwrite it", fileVersion, schemaVersion, true);
        }
        if (fileVersion == schemaVersion) {
            migrationPending = false;
            return new MigrationRun(root, fileVersion, fileVersion, null);
        }

        List<ConfigMigration> sequence = new ArrayList<>();
        int version = fileVersion;
        while (version < schemaVersion) {
            ConfigMigration migration = migrations.get(version);
            if (migration == null) {
                migrationPending = true;
                throw new ConfigMigrationException("No config migration registered from version " + version
                        + " toward supported version " + schemaVersion, fileVersion, schemaVersion);
            }
            if (migration.toVersion() <= version || migration.toVersion() > schemaVersion) {
                migrationPending = true;
                throw new ConfigMigrationException("Invalid migration step " + migration.fromVersion() + " -> "
                        + migration.toVersion() + " for supported version " + schemaVersion,
                        fileVersion, schemaVersion);
            }
            sequence.add(migration);
            version = migration.toVersion();
        }

        Path backup;
        try {
            backup = createMigrationBackup(originalContents, fileVersion);
        } catch (IOException exception) {
            migrationPending = true;
            throw new ConfigMigrationException("Could not back up config before migration", fileVersion,
                    schemaVersion, exception);
        }

        migrationPending = true;
        JsonObject migrated = root.deepCopy();
        migrated.remove(SCHEMA_VERSION_FIELD);
        version = fileVersion;
        for (ConfigMigration migration : sequence) {
            try {
                JsonObject result = migration.migrate(migrated.deepCopy());
                if (result == null) {
                    throw new IllegalStateException("Migration returned null JSON");
                }
                migrated = result.deepCopy();
            } catch (RuntimeException exception) {
                throw new ConfigMigrationException("Config migration " + migration.fromVersion() + " -> "
                        + migration.toVersion() + " failed", fileVersion, schemaVersion, exception);
            }
            version = migration.toVersion();
            migrated.addProperty(SCHEMA_VERSION_FIELD, version);
        }
        return new MigrationRun(migrated, fileVersion, version, backup);
    }

    private int readSchemaVersion(JsonObject root) {
        if (!root.has(SCHEMA_VERSION_FIELD)) {
            return 0;
        }
        JsonElement element = root.get(SCHEMA_VERSION_FIELD);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new ConfigMigrationException("Invalid config schema version metadata in " + path,
                    -1, schemaVersion);
        }
        try {
            int version = element.getAsBigDecimal().intValueExact();
            if (version < 0) {
                throw new ConfigMigrationException("Config schema version cannot be negative: " + version,
                        version, schemaVersion);
            }
            return version;
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new ConfigMigrationException("Config schema version must be a non-negative integer",
                    -1, schemaVersion, exception);
        }
    }

    private Path createMigrationBackup(byte[] contents, int fileVersion) throws IOException {
        String backupName = path.getFileName() + ".pre-v" + fileVersion + ".bak";
        Path parent = path.toAbsolutePath().getParent();
        Path backupBase = parent.resolve(backupName);
        for (int suffix = 0; suffix < 1000; suffix++) {
            Path backup = suffix == 0 ? backupBase
                    : parent.resolve(backupName + "." + suffix);
            try {
                Files.write(backup, contents, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return backup;
            } catch (FileAlreadyExistsException ignored) {
                // Keep every prior backup; try the next deterministic suffix.
            } catch (IOException exception) {
                try {
                    Files.deleteIfExists(backup);
                } catch (IOException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
                throw exception;
            }
        }
        throw new IOException("Could not create a unique config migration backup beside " + path);
    }

    private T copyConfig(T source) {
        return copyConfig(schema.serialize(source));
    }

    private T copyConfig(JsonObject snapshot) {
        return type.cast(schema.mergeFromJson(snapshot, defaultFactory.get(),
                message -> LOGGER.warn("[{}] {}", path, message)));
    }

    private ConfigValidationResult<T> validateCandidate(T candidate, T fallback) {
        ConfigValidationResult<Object> fieldValidation = schema.validate(candidate, fallback);
        List<ConfigValidationIssue> issues = new ArrayList<>(fieldValidation.issues());
        T value = type.cast(fieldValidation.value());
        if (!fieldValidation.isValid()) {
            return new ConfigValidationResult<>(value, issues);
        }
        for (ConfigValidator<T> validator : validators) {
            ConfigValidationResult<T> custom = validator.validate(value);
            issues.addAll(custom.issues());
            if (custom.value() == null || !type.isInstance(custom.value())) {
                issues.add(new ConfigValidationIssue(type.getName(), custom.value(),
                        "A config validator returned a null or incompatible config instance",
                        ConfigValidationIssue.Action.REJECTED, null));
                return new ConfigValidationResult<>(value, issues);
            }
            value = custom.value();
            if (!custom.isValid()) {
                return new ConfigValidationResult<>(value, issues);
            }
            ConfigValidationResult<Object> normalized = schema.validate(value, fallback);
            issues.addAll(normalized.issues());
            value = type.cast(normalized.value());
            if (!normalized.isValid()) {
                return new ConfigValidationResult<>(value, issues);
            }
        }
        return new ConfigValidationResult<>(value, issues);
    }

    private T restoreSnapshot(JsonObject snapshot, T instance) {
        return type.cast(schema.mergeFromJson(snapshot, instance,
                message -> LOGGER.warn("[{}] {}", path, message)));
    }

    private JsonObject serializeForPersistence(T instance) {
        JsonObject root = schema.serialize(instance);
        root.addProperty(SCHEMA_VERSION_FIELD, schemaVersion);
        return root;
    }

    private void writeToDisk(T instance) {
        try {
            writeJsonToDisk(serializeForPersistence(instance));
            lastSuccessfulSave = Instant.now();
            lastPersistenceError = null;
        } catch (IOException exception) {
            lastPersistenceError = exception;
            LOGGER.error("Failed to write config to {}", path, exception);
            throw new IllegalStateException("Could not create config file " + path, exception);
        } catch (RuntimeException exception) {
            lastPersistenceError = exception;
            LOGGER.error("Failed to serialize or write config to {}", path, exception);
            throw exception;
        }
    }

    private void writeJsonToDisk(JsonObject root) throws IOException {
        ensureNotForwardVersionOnDisk();
        byte[] contents = GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
        Path target = path.toAbsolutePath();
        Path parent = target.getParent();
        Path temporary = null;
        IOException failure = null;
        try {
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, ".franklylib-config-", ".tmp");
            Files.write(temporary, contents);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            lastKnownFileHash = hash(contents);
        } catch (IOException exception) {
            failure = exception;
            throw exception;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException cleanupException) {
                    if (failure != null) {
                        failure.addSuppressed(cleanupException);
                    } else {
                        throw cleanupException;
                    }
                }
            }
        }
    }

    private void ensureNotForwardVersionOnDisk() throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        JsonObject existing;
        try {
            existing = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException exception) {
            return;
        }
        int fileVersion = readSchemaVersion(existing);
        if (fileVersion > schemaVersion) {
            throw new ConfigMigrationException("Config file version " + fileVersion
                    + " is newer than supported version " + schemaVersion + "; refusing to overwrite it",
                    fileVersion, schemaVersion, true);
        }
    }

    private static String hash(byte[] contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record MigrationRun(JsonObject root, int fromVersion, int toVersion, Path backupPath) {
        boolean migrated() {
            return fromVersion < toVersion;
        }
    }

    // -------------------------------------------------------------------
    // Builder
    // -------------------------------------------------------------------

    public static <T> Builder<T> builder(Class<T> type, Supplier<T> defaultFactory) {
        return new Builder<>(type, defaultFactory);
    }

    public static final class Builder<T> {
        private final Class<T> type;
        private final Supplier<T> defaultFactory;
        private Path path;
        private int autosaveIntervalTicks = 20 * 60 * 5; // ~5 minutes
        private int staleCheckIntervalTicks = 20 * 10; // ~10 seconds
        private ConfigScope scope = ConfigScope.COMMON;
        private int schemaVersion;
        private Executor callbackExecutor = Runnable::run;
        private final List<ConfigValidator<T>> validators = new ArrayList<>();
        private final Map<Integer, ConfigMigration> migrations = new HashMap<>();

        private Builder(Class<T> type, Supplier<T> defaultFactory) {
            this.type = type;
            this.defaultFactory = defaultFactory;
        }

        public Builder<T> path(Path path) {
            this.path = path;
            return this;
        }

        /**
         * Declares the config's purpose without changing storage or enabling
         * synchronization. Defaults to {@link ConfigScope#COMMON}.
         */
        public Builder<T> scope(ConfigScope scope) {
            if (scope == null) {
                throw new IllegalArgumentException("scope cannot be null");
            }
            this.scope = scope;
            return this;
        }

        /** Declares the current JSON schema version; unversioned files are version zero. */
        public Builder<T> schemaVersion(int schemaVersion) {
            if (schemaVersion < 0) {
                throw new IllegalArgumentException("schemaVersion cannot be negative");
            }
            this.schemaVersion = schemaVersion;
            return this;
        }

        /** Registers one migration step, keyed by its source version. */
        public Builder<T> migration(ConfigMigration migration) {
            if (migration == null) {
                throw new IllegalArgumentException("migration cannot be null");
            }
            int fromVersion = migration.fromVersion();
            int toVersion = migration.toVersion();
            if (fromVersion < 0 || toVersion <= fromVersion) {
                throw new IllegalArgumentException("A migration must advance from a non-negative version");
            }
            if (migrations.putIfAbsent(fromVersion, migration) != null) {
                throw new IllegalArgumentException("A migration from version " + fromVersion + " is already registered");
            }
            return this;
        }

        /** How often {@link #tick()} checks for unsaved changes to flush. 0 disables autosave (manual {@link #save()} only). */
        public Builder<T> autosaveTicks(int ticks) {
            this.autosaveIntervalTicks = ticks;
            return this;
        }

        /** How often {@link #tick()} checks whether the file changed externally. 0 disables the check. */
        public Builder<T> staleCheckTicks(int ticks) {
            this.staleCheckIntervalTicks = ticks;
            return this;
        }

        /**
         * Chooses the executor used for {@link #onSave(Consumer)} callbacks.
         * By default callbacks run on the thread performing the save.
         */
        public Builder<T> callbackExecutor(Executor callbackExecutor) {
            if (callbackExecutor == null) {
                throw new IllegalArgumentException("callbackExecutor cannot be null");
            }
            this.callbackExecutor = callbackExecutor;
            return this;
        }

        /**
         * Adds a whole-config validator, useful for conditional rules,
         * cross-field validation and normalization.
         */
        public Builder<T> validator(ConfigValidator<T> validator) {
            if (validator == null) {
                throw new IllegalArgumentException("validator cannot be null");
            }
            validators.add(validator);
            return this;
        }

        public FranklyConfigHolder<T> build() {
            if (path == null) {
                throw new IllegalStateException("FranklyConfigHolder.Builder requires .path(...)");
            }
            ConfigSchema schema = ConfigSchema.of(type);
            for (ConfigFieldEntry entry : schema.entries()) {
                if (entry.id().equals(SCHEMA_VERSION_FIELD) || entry.aliases().contains(SCHEMA_VERSION_FIELD)) {
                    throw new ConfigSchemaException("Config field '" + entry.id()
                            + "' conflicts with reserved schema metadata field " + SCHEMA_VERSION_FIELD);
                }
            }
            for (ConfigMigration migration : migrations.values()) {
                if (migration.toVersion() > schemaVersion) {
                    throw new IllegalStateException("Migration target " + migration.toVersion()
                            + " exceeds configured schema version " + schemaVersion);
                }
            }
            return new FranklyConfigHolder<>(type, schema, path, defaultFactory, autosaveIntervalTicks,
                    staleCheckIntervalTicks, callbackExecutor, validators, scope, schemaVersion, migrations);
        }
    }
}
