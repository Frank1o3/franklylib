package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.client.gui.FranklyCheckbox;
import com.frank1o3.franklylib.client.gui.FranklyButton;
import com.frank1o3.franklylib.client.gui.FranklyDropdown;
import com.frank1o3.franklylib.client.gui.FranklyInputBox;
import com.frank1o3.franklylib.client.gui.FranklyNumberInput;
import com.frank1o3.franklylib.client.gui.FranklyTextBox;
import com.frank1o3.franklylib.config.ConfigFieldEntry;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves client widget factories from an entry's preferred widget id or
 * declared Java type. Complex entries can provide a custom widget factory.
 */
@Environment(EnvType.CLIENT)
public final class ConfigWidgetProviderRegistry {

    private static final Map<Class<?>, ConfigWidgetProvider> TYPE_PROVIDERS = new ConcurrentHashMap<>();
    private static final Map<String, ConfigWidgetProvider> NAMED_PROVIDERS = new ConcurrentHashMap<>();

    static {
        ConfigWidgetProvider booleanProvider = context -> FranklyCheckbox.builder()
                .bounds(context.x(), context.y(), Math.min(context.width(), 14), context.height())
                .label(Component.empty())
                .checked(Boolean.TRUE.equals(context.value()))
                .onToggle(context.onChanged()::accept)
                .build();
        ConfigWidgetProvider numberProvider = ConfigWidgetProviderRegistry::numberWidget;
        ConfigWidgetProvider textProvider = ConfigWidgetProviderRegistry::textWidget;
        ConfigWidgetProvider identifierProvider = ConfigWidgetProviderRegistry::identifierWidget;
        ConfigWidgetProvider enumProvider = ConfigWidgetProviderRegistry::enumWidget;

        registerDefaultWidget("franklylib:boolean", booleanProvider);
        registerDefaultWidget("franklylib:number", numberProvider);
        registerDefaultWidget("franklylib:text", textProvider);
        registerDefaultWidget("franklylib:identifier", identifierProvider);
        registerDefaultWidget("franklylib:enum", enumProvider);

        registerDefaultType(boolean.class, booleanProvider);
        registerDefaultType(Boolean.class, booleanProvider);
        registerDefaultType(byte.class, numberProvider);
        registerDefaultType(Byte.class, numberProvider);
        registerDefaultType(short.class, numberProvider);
        registerDefaultType(Short.class, numberProvider);
        registerDefaultType(int.class, numberProvider);
        registerDefaultType(Integer.class, numberProvider);
        registerDefaultType(float.class, numberProvider);
        registerDefaultType(Float.class, numberProvider);
        registerDefaultType(double.class, numberProvider);
        registerDefaultType(Double.class, numberProvider);
        registerDefaultType(long.class, textProvider);
        registerDefaultType(Long.class, textProvider);
        registerDefaultType(char.class, textProvider);
        registerDefaultType(Character.class, textProvider);
        registerDefaultType(String.class, textProvider);
        registerDefaultType(Identifier.class, identifierProvider);
        registerDefaultType(UUID.class, textProvider);
        registerDefaultType(Path.class, textProvider);
    }

    private ConfigWidgetProviderRegistry() {
    }

    /** Registers a namespaced provider id for use by {@code @ConfigEntry(widget = "...")}. */
    public static void registerWidget(String widgetId, ConfigWidgetProvider provider) {
        requireWidgetId(widgetId);
        Objects.requireNonNull(provider, "provider");
        if (NAMED_PROVIDERS.putIfAbsent(widgetId, provider) != null) {
            throw new IllegalArgumentException("A config widget provider is already registered as " + widgetId);
        }
    }

    /** Replaces a named provider, including a built-in provider. */
    public static void replaceWidget(String widgetId, ConfigWidgetProvider provider) {
        requireWidgetId(widgetId);
        NAMED_PROVIDERS.put(widgetId, Objects.requireNonNull(provider, "provider"));
    }

    /** Registers a type provider without replacing an existing registration. */
    public static void registerType(Class<?> type, ConfigWidgetProvider provider) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(provider, "provider");
        if (TYPE_PROVIDERS.putIfAbsent(type, provider) != null) {
            throw new IllegalArgumentException("A config widget provider is already registered for " + type.getName());
        }
    }

    /** Replaces the provider selected for an exact Java type. */
    public static void replaceType(Class<?> type, ConfigWidgetProvider provider) {
        TYPE_PROVIDERS.put(Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(provider, "provider"));
    }

    /** Resolves a factory or returns {@code null} when no editor is available. */
    public static ConfigWidgetProvider providerFor(ConfigFieldEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (!entry.widget().isBlank()) {
            ConfigWidgetProvider preferred = NAMED_PROVIDERS.get(entry.widget());
            if (preferred == null) {
                throw new IllegalArgumentException("Unknown config widget provider '" + entry.widget()
                        + "' for entry " + entry.id());
            }
            return preferred;
        }
        ConfigWidgetProvider collectionProvider = stringCollectionProvider(entry);
        if (collectionProvider != null) {
            return collectionProvider;
        }
        ConfigWidgetProvider mapProvider = stringMapProvider(entry);
        if (mapProvider != null) {
            return mapProvider;
        }
        ConfigWidgetProvider optionalProvider = optionalProvider(entry);
        if (optionalProvider != null) {
            return optionalProvider;
        }
        ConfigWidgetProvider provider = TYPE_PROVIDERS.get(entry.type());
        return provider != null ? provider : entry.type().isEnum()
                ? NAMED_PROVIDERS.get("franklylib:enum")
                : null;
    }

    /** Creates the selected widget, or fails explicitly if the field has no provider. */
    public static AbstractWidget createWidget(ConfigWidgetContext context) {
        Objects.requireNonNull(context, "context");
        if (context.entry().readOnly()) {
            return readOnlyWidget(context);
        }
        ConfigWidgetProvider provider = providerFor(context.entry());
        if (provider == null) {
            throw new IllegalArgumentException("No config widget provider for entry '" + context.entry().id()
                    + "' of type " + context.entry().type().getTypeName());
        }
        AbstractWidget widget = provider.create(context);
        if (widget == null) {
            throw new IllegalStateException("Config widget provider returned null for entry "
                    + context.entry().id());
        }
        return widget;
    }

    private static AbstractWidget readOnlyWidget(ConfigWidgetContext context) {
        String unit = unitSuffix(context.entry());
        Component text = context.label().copy()
                .append(Component.literal(": " + String.valueOf(context.value()) + unit));
        return FranklyTextBox.builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .text(text)
                .build();
    }

    private static AbstractWidget numberWidget(ConfigWidgetContext context) {
        Class<?> type = context.entry().type();
        double initial = context.value() instanceof Number number ? number.doubleValue() : 0.0;
        double min = Double.isFinite(context.entry().min()) ? context.entry().min() : defaultMinimum(type);
        double max = Double.isFinite(context.entry().max()) ? context.entry().max() : defaultMaximum(type);
        boolean integer = type == byte.class || type == Byte.class || type == short.class || type == Short.class
                || type == int.class || type == Integer.class;
        return FranklyNumberInput.builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .min(min)
                .max(max)
                .step(integer ? 1.0 : 0.1)
                .integer(integer)
                .initialValue(initial)
                .formatter(value -> Component.literal(value + unitSuffix(context.entry())))
                .onValueCommitted(value -> context.onChanged().accept(convertNumber(type, value)))
                .build();
    }

    private static String unitSuffix(ConfigFieldEntry entry) {
        return entry.unit().isBlank() ? "" : " " + entry.unit();
    }

    private static double defaultMinimum(Class<?> type) {
        if (type == byte.class || type == Byte.class) return Byte.MIN_VALUE;
        if (type == short.class || type == Short.class) return Short.MIN_VALUE;
        if (type == int.class || type == Integer.class) return Integer.MIN_VALUE;
        if (type == float.class || type == Float.class) return -Float.MAX_VALUE;
        return -Double.MAX_VALUE;
    }

    private static double defaultMaximum(Class<?> type) {
        if (type == byte.class || type == Byte.class) return Byte.MAX_VALUE;
        if (type == short.class || type == Short.class) return Short.MAX_VALUE;
        if (type == int.class || type == Integer.class) return Integer.MAX_VALUE;
        if (type == float.class || type == Float.class) return Float.MAX_VALUE;
        return Double.MAX_VALUE;
    }

    private static Object convertNumber(Class<?> type, double value) {
        if (type == byte.class || type == Byte.class) return (byte) value;
        if (type == short.class || type == Short.class) return (short) value;
        if (type == int.class || type == Integer.class) return (int) value;
        if (type == float.class || type == Float.class) return (float) value;
        return value;
    }

    private static AbstractWidget textWidget(ConfigWidgetContext context) {
        Class<?> type = context.entry().type();
        String initial = context.value() == null ? "" : context.value().toString();
        if (type == String.class) {
            return FranklyInputBox.builder()
                    .bounds(context.x(), context.y(), context.width(), context.height())
                    .initialValue(initial)
                    .onChanged(context.onChanged()::accept)
                    .build();
        }
        return FranklyInputBox.builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .initialValue(initial)
                .onSubmit(value -> submitTextValue(context, type, value))
                .build();
    }

    private static void submitTextValue(ConfigWidgetContext context, Class<?> type, String value) {
        try {
            Object parsed;
            if (type == long.class || type == Long.class) {
                parsed = Long.valueOf(value);
            } else if (type == char.class || type == Character.class) {
                if (value.length() != 1) {
                    throw new IllegalArgumentException("Expected exactly one character");
                }
                parsed = value.charAt(0);
            } else if (type == UUID.class) {
                parsed = UUID.fromString(value);
            } else if (type == Path.class) {
                parsed = Path.of(value);
            } else {
                throw new IllegalArgumentException("No text parser for " + type.getTypeName());
            }
            context.onChanged().accept(parsed);
        } catch (IllegalArgumentException exception) {
            context.onInvalidInput().accept(exception.getMessage());
        }
    }

    private static AbstractWidget identifierWidget(ConfigWidgetContext context) {
        String initial = context.value() == null ? "" : context.value().toString();
        return FranklyInputBox.builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .initialValue(initial)
                .onSubmit(value -> {
                    Identifier parsed = Identifier.tryParse(value);
                    if (parsed != null) {
                        context.onChanged().accept(parsed);
                    } else {
                        context.onInvalidInput().accept("Invalid identifier");
                    }
                })
                .build();
    }

    private static AbstractWidget enumWidget(ConfigWidgetContext context) {
        List<Object> options = Arrays.stream(context.entry().type().getEnumConstants())
                .map(value -> (Object) value)
                .toList();
        return FranklyDropdown.<Object>builder()
                .bounds(context.x(), context.y(), context.width(), context.height())
                .options(options)
                .current(context.value())
                .labelMapper(value -> Component.literal(((Enum<?>) value).name()))
                .onSelect(context.onChanged()::accept)
                .build();
    }

    private static ConfigWidgetProvider stringCollectionProvider(ConfigFieldEntry entry) {
        boolean isList = entry.type() == List.class;
        boolean isSet = entry.type() == java.util.Set.class;
        Type genericType = entry.genericType();
        if ((!isList && !isSet) || !(genericType instanceof ParameterizedType parameterized)
                || parameterized.getActualTypeArguments().length != 1
                || !(parameterized.getActualTypeArguments()[0] instanceof Class<?> elementType)
                || !ConfigWidgetValueParser.supports(elementType)) {
            return null;
        }
        return context -> {
            Object current = context.currentValue().get();
            Collection<?> values = current instanceof Collection<?> collection ? collection : List.of();
            return FranklyButton.builder()
                    .bounds(context.x(), context.y(), context.width(), context.height())
                    .message(Component.literal("Edit " + values.size() + " items"))
                    .onPress(button -> {
                        Minecraft.getInstance().gui.setScreen(new ConfigCollectionEditorScreen(
                                context.label(), context.parent(), values, elementType, isSet, context.onChanged()));
                    })
                    .build();
        };
    }

    private static ConfigWidgetProvider stringMapProvider(ConfigFieldEntry entry) {
        Type genericType = entry.genericType();
        if (entry.type() != Map.class || !(genericType instanceof ParameterizedType parameterized)
                || parameterized.getActualTypeArguments().length != 2
                || parameterized.getActualTypeArguments()[0] != String.class
                || !(parameterized.getActualTypeArguments()[1] instanceof Class<?> valueType)
                || !ConfigWidgetValueParser.supports(valueType)) {
            return null;
        }
        return context -> {
            Object current = context.currentValue().get();
            Map<?, ?> values = current instanceof Map<?, ?> map ? map : Map.of();
            return FranklyButton.builder()
                    .bounds(context.x(), context.y(), context.width(), context.height())
                    .message(Component.literal("Edit " + values.size() + " entries"))
                    .onPress(button -> Minecraft.getInstance().gui.setScreen(new ConfigStringMapScreen(
                            context.label(), context.parent(), values, valueType, context.onChanged())))
                    .build();
        };
    }

    private static ConfigWidgetProvider optionalProvider(ConfigFieldEntry entry) {
        Type genericType = entry.genericType();
        if (entry.type() != Optional.class || !(genericType instanceof ParameterizedType parameterized)
                || parameterized.getActualTypeArguments().length != 1
                || !(parameterized.getActualTypeArguments()[0] instanceof Class<?> valueType)
                || !ConfigWidgetValueParser.supports(valueType)) {
            return null;
        }
        return context -> {
            Object current = context.currentValue().get();
            Optional<?> value = current instanceof Optional<?> optional ? optional : Optional.empty();
            return FranklyButton.builder()
                    .bounds(context.x(), context.y(), context.width(), context.height())
                    .message(Component.literal(value.map(ignored -> "Edit value").orElse("Set value")))
                    .onPress(button -> Minecraft.getInstance().gui.setScreen(new ConfigOptionalEditorScreen(
                            context.label(), context.parent(), value, valueType, context.onChanged())))
                    .build();
        };
    }

    private static void registerDefaultType(Class<?> type, ConfigWidgetProvider provider) {
        TYPE_PROVIDERS.put(type, provider);
    }

    private static void registerDefaultWidget(String widgetId, ConfigWidgetProvider provider) {
        NAMED_PROVIDERS.put(widgetId, provider);
    }

    private static void requireWidgetId(String widgetId) {
        if (widgetId == null || widgetId.isBlank()) {
            throw new IllegalArgumentException("widgetId cannot be null or blank");
        }
    }
}
