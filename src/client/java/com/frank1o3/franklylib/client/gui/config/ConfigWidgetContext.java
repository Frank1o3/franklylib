package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.config.ConfigFieldEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Entry data and layout bounds supplied to a config widget provider. */
public record ConfigWidgetContext(
        ConfigFieldEntry entry,
        int x,
        int y,
        int width,
        int height,
        Object value,
        Consumer<Object> onChanged,
        Consumer<String> onInvalidInput,
        @Nullable Screen parent,
        Supplier<Object> currentValue) {

    public ConfigWidgetContext {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(onChanged, "onChanged");
        Objects.requireNonNull(onInvalidInput, "onInvalidInput");
        Objects.requireNonNull(currentValue, "currentValue");
    }

    public ConfigWidgetContext(ConfigFieldEntry entry, int x, int y, int width, int height, Object value,
            Consumer<Object> onChanged, Consumer<String> onInvalidInput) {
        this(entry, x, y, width, height, value, onChanged, onInvalidInput, null);
    }

    public ConfigWidgetContext(ConfigFieldEntry entry, int x, int y, int width, int height, Object value,
            Consumer<Object> onChanged, Consumer<String> onInvalidInput, @Nullable Screen parent) {
        this(entry, x, y, width, height, value, onChanged, onInvalidInput, parent, () -> value);
    }

    public Component label() {
        String displayName = entry.displayName();
        return displayName.equals(entry.id())
                ? Component.literal(displayName)
                : Component.translatable(displayName);
    }
}
