package com.frank1o3.franklylib.config;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One resolved {@code @ConfigEntry} member: where its value lives
 * ({@link #accessor}), how to read/write it as JSON ({@link #handler}), and
 * its constraints. Built once per class by {@link ConfigSchema} and cached —
 * this is deliberately not re-derived on every save/load.
 */
public final class ConfigFieldEntry {

    private final String id;
    private final String comment;
    private final String displayName;
    private final String description;
    private final String category;
    private final String subcategory;
    private final int order;
    private final String widget;
    private final String tooltip;
    private final String unit;
    private final boolean restartRequired;
    private final boolean readOnly;
    private final boolean sync;
    private final List<String> aliases;
    private final Class<?> type;
    private final Type genericType;
    private final Range range;
    private final StringLength stringLength;
    private final Pattern pattern;
    private final Size size;
    private final Set<String> allowedValues;
    private final double min;
    private final double max;

    /** Null for a leaf value entry; set instead of {@link #handler} for a nested group. */
    private final ConfigSchema nestedSchema;
    /** Null for a nested group entry. */
    private final ConfigValueHandler<Object> handler;

    private final ConfigAccessor accessor;

    ConfigFieldEntry(String id, String comment, String displayName, String description, String category,
            String subcategory, int order, String widget, String tooltip, String unit, boolean restartRequired,
            boolean readOnly, boolean sync, List<String> aliases, Class<?> type, Type genericType, Range range,
            StringLength stringLength, Pattern pattern, Size size, Set<String> allowedValues, double min, double max,
            ConfigSchema nestedSchema, ConfigValueHandler<Object> handler, ConfigAccessor accessor) {
        this.id = id;
        this.comment = comment;
        this.displayName = displayName;
        this.description = description;
        this.category = category;
        this.subcategory = subcategory;
        this.order = order;
        this.widget = widget;
        this.tooltip = tooltip;
        this.unit = unit;
        this.restartRequired = restartRequired;
        this.readOnly = readOnly;
        this.sync = sync;
        this.aliases = aliases;
        this.type = type;
        this.genericType = genericType;
        this.range = range;
        this.stringLength = stringLength;
        this.pattern = pattern;
        this.size = size;
        this.allowedValues = allowedValues;
        this.min = min;
        this.max = max;
        this.nestedSchema = nestedSchema;
        this.handler = handler;
        this.accessor = accessor;
    }

    public String id() {
        return id;
    }

    public String comment() {
        return comment;
    }

    public String displayName() {
        return displayName.isBlank() ? id : displayName;
    }

    public String description() {
        return description;
    }

    public String category() {
        return category;
    }

    public String subcategory() {
        return subcategory;
    }

    public int order() {
        return order;
    }

    public String widget() {
        return widget;
    }

    public String tooltip() {
        return tooltip;
    }

    public String unit() {
        return unit;
    }

    public boolean restartRequired() {
        return restartRequired;
    }

    public boolean readOnly() {
        return readOnly;
    }

    public boolean sync() {
        return sync;
    }

    public List<String> aliases() {
        return aliases;
    }

    public Class<?> type() {
        return type;
    }

    /** Complete reflective type, including generic arguments where declared. */
    public Type genericType() {
        return genericType;
    }

    Range range() {
        return range;
    }

    StringLength stringLength() {
        return stringLength;
    }

    Pattern pattern() {
        return pattern;
    }

    Size size() {
        return size;
    }

    Set<String> allowedValues() {
        return allowedValues;
    }

    public double min() {
        return min;
    }

    public double max() {
        return max;
    }

    public boolean isNestedGroup() {
        return nestedSchema != null;
    }

    ConfigSchema nestedSchema() {
        return nestedSchema;
    }

    ConfigValueHandler<Object> handler() {
        return handler;
    }

    ConfigAccessor accessor() {
        return accessor;
    }
}
