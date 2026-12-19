package com.frank1o3.franklylib.config;

import java.util.List;

/** One editable leaf (or custom-widget group) and its nested schema path. */
public record ConfigEditEntry(List<String> path, ConfigFieldEntry entry) {

    public ConfigEditEntry {
        path = List.copyOf(path);
    }

    public String pathString() {
        return String.join(".", path);
    }
}
