package com.frank1o3.franklylib.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Isolated draft for editing a config before applying it to its holder.
 * Applying fails if the holder changed after this session began.
 */
public final class ConfigEditSession<T> {

    private final FranklyConfigHolder<T> holder;
    private final Class<T> type;
    private final ConfigSchema schema;
    private final T baseline;
    private final T defaults;
    private final long baseRevision;
    private final List<ConfigEditEntry> entries;
    private T draft;
    private boolean closed;

    ConfigEditSession(FranklyConfigHolder<T> holder, Class<T> type, ConfigSchema schema, T draft, T baseline,
            T defaults, long baseRevision) {
        this.holder = holder;
        this.type = type;
        this.schema = schema;
        this.draft = draft;
        this.baseline = baseline;
        this.defaults = defaults;
        this.baseRevision = baseRevision;
        this.entries = flattenEntries(schema, List.of());
    }

    /** Flattened editable fields; nested groups are represented by their leaf paths. */
    public List<ConfigEditEntry> entries() {
        return entries;
    }

    public synchronized Object value(List<String> path) {
        ensureOpen();
        return schema.valueAtPath(draft, path);
    }

    /** Changes only the local draft; it does not mutate or save the holder. */
    public synchronized void set(List<String> path, Object value) {
        ensureOpen();
        draft = type.cast(schema.withValueAtPath(draft, path, value, defaults));
    }

    /** Restores one entry from a fresh default configuration. */
    public synchronized void reset(List<String> path) {
        ensureOpen();
        set(path, schema.valueAtPath(defaults, path));
    }

    public synchronized boolean isDirty() {
        ensureOpen();
        return !schema.serialize(draft).equals(schema.serialize(baseline));
    }

    /** Validates and normalizes the draft without committing it to the holder. */
    public synchronized ConfigValidationResult<T> validate() {
        ensureOpen();
        ConfigValidationResult<T> result = holder.validateEditDraft(draft, baseline);
        if (result.isValid()) {
            draft = result.value();
        }
        return result;
    }

    /** Applies the draft once; the holder validates it again before committing. */
    public synchronized T apply() {
        ensureOpen();
        T applied = holder.applyEditDraft(draft, baseRevision);
        closed = true;
        return applied;
    }

    /** Closes the session and drops the draft without changing the holder. */
    public synchronized void discard() {
        ensureOpen();
        closed = true;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    private List<ConfigEditEntry> flattenEntries(ConfigSchema currentSchema, List<String> parentPath) {
        List<ConfigEditEntry> flattened = new ArrayList<>();
        for (ConfigFieldEntry entry : currentSchema.entries()) {
            List<String> path = new ArrayList<>(parentPath);
            path.add(entry.id());
            if (entry.isNestedGroup() && entry.widget().isBlank() && !entry.readOnly()) {
                flattened.addAll(flattenEntries(entry.nestedSchema(), path));
            } else {
                flattened.add(new ConfigEditEntry(path, entry));
            }
        }
        return List.copyOf(flattened);
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Config edit session is closed");
        }
    }
}
