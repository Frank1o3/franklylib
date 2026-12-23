package com.frank1o3.franklylib.client.gui.style;

import com.frank1o3.franklylib.FranklyLib;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Resource-pack UI themes loaded from {@code assets/<namespace>/ui_styles/*.json}. */
@Environment(EnvType.CLIENT)
public final class FranklyUiStyles {

    private static volatile String resourceDirectory = "ui_styles";
    private static volatile Map<Identifier, ResolvedTheme> definitions = Map.of();

    private FranklyUiStyles() {
    }

    /**
     * Changes the path below {@code assets/<namespace>} scanned on the next resource reload.
     * For example, {@code setResourceDirectory("my_mod/ui_styles")} lets a mod keep these
     * files beside its own assets. Call during client initialisation.
     */
    public static void setResourceDirectory(String directory) {
        if (directory == null || directory.isBlank() || directory.startsWith("/") || directory.endsWith("/")) {
            throw new IllegalArgumentException("UI style directory must be a relative, non-empty path");
        }
        resourceDirectory = directory;
    }

    public static String getResourceDirectory() {
        return resourceDirectory;
    }

    public static @Nullable FranklyUiStyle get(@Nullable Identifier styleId) {
        ResolvedTheme theme = styleId == null ? null : definitions.get(styleId);
        return theme == null ? null : theme.style();
    }

    /** Returns the requested theme, or the supplied in-code defaults when it does not exist. */
    public static FranklyUiStyle resolve(@Nullable Identifier styleId, FranklyUiStyle fallback) {
        FranklyUiStyle style = get(styleId);
        return style != null ? style : fallback;
    }

    /** Resolves a component's base style, optional variant, and interaction-state overrides. */
    public static FranklyUiStyle resolveComponent(@Nullable Identifier themeId, String component,
            @Nullable String variant, ComponentState state, FranklyUiStyle fallback) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(fallback, "fallback");
        ResolvedTheme theme = themeId == null ? null : definitions.get(themeId);
        if (theme == null) {
            return fallback;
        }
        return resolveComponent(theme, component, variant, state);
    }

    static FranklyUiStyle resolveComponent(ResolvedTheme theme, String component,
            @Nullable String variant, ComponentState state) {
        Objects.requireNonNull(theme, "theme");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(state, "state");
        JsonElement element = theme.components().get(component);
        if (element == null) {
            if (variant != null) {
                throw new IllegalArgumentException("Unknown style variant '" + variant
                        + "' for component '" + component + "'");
            }
            return theme.style();
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("Component style '" + component + "' must be an object");
        }

        JsonObject definition = element.getAsJsonObject();
        FranklyUiStyle resolved = parseStyle(without(definition, "variants", "states"),
                theme.style(), theme.tokens());
        JsonObject variants = object(definition, "variants");
        JsonObject variantDefinition = new JsonObject();
        if (variant != null) {
            if (!variants.has(variant) || !variants.get(variant).isJsonObject()) {
                throw new IllegalArgumentException("Unknown style variant '" + variant
                        + "' for component '" + component + "'");
            }
            variantDefinition = variants.getAsJsonObject(variant);
        }
        resolved = parseStyle(without(variantDefinition, "states"), resolved, theme.tokens());

        JsonObject componentStates = object(definition, "states");
        resolved = parseStyle(object(componentStates, state.key()), resolved, theme.tokens());
        JsonObject variantStates = object(object(variantDefinition, "states"), state.key());
        return parseStyle(variantStates, resolved, theme.tokens());
    }

    public static void registerReloadListener() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(FranklyLib.id("ui_styles"),
                (ResourceManagerReloadListener) manager -> {
                    String directory = resourceDirectory;
                    String prefix = directory + "/";
                    Map<Identifier, JsonObject> raw = new HashMap<>();
                    manager.listResources(directory, id -> id.getPath().endsWith(".json"))
                            .forEach((fileId, resource) -> {
                                if (!fileId.getPath().startsWith(prefix)) {
                                    return;
                                }
                                String path = fileId.getPath().substring(prefix.length(),
                                        fileId.getPath().length() - 5);
                                Identifier styleId = Identifier.fromNamespaceAndPath(fileId.getNamespace(), path);
                                readStyle(styleId, resource).ifPresent(root -> raw.put(styleId, root));
                            });
                    definitions = resolveDefinitions(raw);
                });
    }

    private static java.util.Optional<JsonObject> readStyle(Identifier id, Resource resource) {
        try (Reader reader = resource.openAsReader()) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("UI style root must be a JSON object");
            }
            return java.util.Optional.of(parsed.getAsJsonObject());
        } catch (Exception exception) {
            FranklyLib.LOGGER.warn("Ignoring invalid UI style {}", id, exception);
            return java.util.Optional.empty();
        }
    }

    static Map<Identifier, ResolvedTheme> resolveDefinitions(Map<Identifier, JsonObject> raw) {
        Map<Identifier, ResolvedTheme> resolved = new HashMap<>();
        for (Identifier id : raw.keySet()) {
            try {
                resolveDefinition(id, raw, resolved, new HashSet<>());
            } catch (Exception exception) {
                FranklyLib.LOGGER.warn("Ignoring UI style {} because its theme definition is invalid", id, exception);
            }
        }
        return Map.copyOf(resolved);
    }

    private static ResolvedTheme resolveDefinition(Identifier id, Map<Identifier, JsonObject> raw,
            Map<Identifier, ResolvedTheme> resolved, Set<Identifier> resolving) {
        ResolvedTheme cached = resolved.get(id);
        if (cached != null) {
            return cached;
        }
        JsonObject root = raw.get(id);
        if (root == null) {
            throw new IllegalArgumentException("Unknown parent style " + id);
        }
        if (!resolving.add(id)) {
            throw new IllegalArgumentException("Circular UI theme inheritance involving " + id);
        }

        ResolvedTheme parent = baseTheme();
        if (root.has("extends")) {
            String parentName = root.get("extends").getAsString();
            Identifier parentId = Identifier.tryParse(parentName);
            if (parentId == null) {
                throw new IllegalArgumentException("Invalid parent style id '" + parentName + "'");
            }
            parent = resolveDefinition(parentId, raw, resolved, resolving);
        }

        Map<String, JsonElement> tokens = new HashMap<>(parent.tokens());
        flattenTokens(object(root, "tokens"), "", tokens);
        FranklyUiStyle style = parseStyle(root, parent.style(), tokens);
        JsonObject components = deepMerge(parent.components(), object(root, "components"));
        validateComponents(components, style, tokens);
        ResolvedTheme result = new ResolvedTheme(style, Map.copyOf(tokens), components);
        resolving.remove(id);
        resolved.put(id, result);
        return result;
    }

    private static ResolvedTheme baseTheme() {
        return new ResolvedTheme(FranklyUiStyle.DEFAULT, Map.of(), new JsonObject());
    }

    private static FranklyUiStyle parseStyle(JsonObject root, FranklyUiStyle fallback,
            Map<String, JsonElement> tokens) {
        JsonObject colors = object(root, "colors");
        JsonObject border = object(root, "border");
        String borderName = string(border, "type",
                string(root, "border_type", fallback.borderType().name().toLowerCase(Locale.ROOT), tokens), tokens);
        FranklyUiStyle.BorderType borderType = switch (borderName.toLowerCase(Locale.ROOT)) {
            case "none" -> FranklyUiStyle.BorderType.NONE;
            case "rounded" -> FranklyUiStyle.BorderType.ROUNDED;
            case "square" -> FranklyUiStyle.BorderType.SQUARE;
            default -> throw new IllegalArgumentException("Unknown border type '" + borderName + "'");
        };
        int accent = color(root, colors, "accent", fallback.accentColor(), tokens);
        int selectedFallback = colors.has("accent") || root.has("accent")
                ? (0x88 << 24) | (accent & 0x00FFFFFF)
                : fallback.selectedBackground();
        int borderColor = color(root, colors, "border", fallback.borderColor(), tokens);
        borderColor = color(root, colors, "border_color", borderColor, tokens);
        return new FranklyUiStyle(
                color(root, colors, "background", fallback.background(), tokens),
                color(root, colors, "hover_background", fallback.hoverBackground(), tokens),
                color(root, colors, "disabled_background", fallback.disabledBackground(), tokens),
                borderColor,
                color(root, colors, "text", fallback.textColor(), tokens),
                color(root, colors, "disabled_text", fallback.disabledTextColor(), tokens),
                accent,
                color(root, colors, "selected_background", selectedFallback, tokens),
                integer(root, "padding", fallback.padding(), tokens), borderType,
                integer(border, "radius", integer(root, "border_radius", fallback.borderRadius(), tokens), tokens),
                Math.max(0, integer(border, "width",
                        integer(root, "border_width", fallback.borderWidth(), tokens), tokens)),
                integer(root, "z_index", integer(root, "zIndex", fallback.zIndex(), tokens), tokens));
    }

    private static JsonObject object(JsonObject root, String key) {
        JsonElement value = root.get(key);
        if (value == null) {
            return new JsonObject();
        }
        if (!value.isJsonObject()) {
            throw new IllegalArgumentException("UI style property '" + key + "' must be an object");
        }
        return value.getAsJsonObject();
    }

    private static JsonObject without(JsonObject object, String... excluded) {
        JsonObject result = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            boolean skip = false;
            for (String key : excluded) {
                if (entry.getKey().equals(key)) {
                    skip = true;
                    break;
                }
            }
            if (!skip) {
                result.add(entry.getKey(), entry.getValue().deepCopy());
            }
        }
        return result;
    }

    private static JsonObject deepMerge(JsonObject base, JsonObject overlay) {
        JsonObject result = base.deepCopy();
        for (Map.Entry<String, JsonElement> entry : overlay.entrySet()) {
            JsonElement current = result.get(entry.getKey());
            JsonElement incoming = entry.getValue();
            result.add(entry.getKey(), current != null && current.isJsonObject() && incoming.isJsonObject()
                    ? deepMerge(current.getAsJsonObject(), incoming.getAsJsonObject())
                    : incoming.deepCopy());
        }
        return result;
    }

    private static void validateComponents(JsonObject components, FranklyUiStyle themeStyle,
            Map<String, JsonElement> tokens) {
        for (Map.Entry<String, JsonElement> entry : components.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                throw new IllegalArgumentException("Component style '" + entry.getKey() + "' must be an object");
            }
            JsonObject definition = entry.getValue().getAsJsonObject();
            FranklyUiStyle componentStyle = parseStyle(without(definition, "variants", "states"),
                    themeStyle, tokens);
            validateStates(object(definition, "states"), componentStyle, tokens);
            for (Map.Entry<String, JsonElement> variant : object(definition, "variants").entrySet()) {
                if (!variant.getValue().isJsonObject()) {
                    throw new IllegalArgumentException("Variant '" + variant.getKey()
                            + "' for component '" + entry.getKey() + "' must be an object");
                }
                JsonObject variantDefinition = variant.getValue().getAsJsonObject();
                FranklyUiStyle variantStyle = parseStyle(without(variantDefinition, "states"),
                        componentStyle, tokens);
                validateStates(object(variantDefinition, "states"), variantStyle, tokens);
            }
        }
    }

    private static void validateStates(JsonObject states, FranklyUiStyle base, Map<String, JsonElement> tokens) {
        Set<String> validStates = new HashSet<>();
        for (ComponentState state : ComponentState.values()) {
            validStates.add(state.key());
        }
        for (Map.Entry<String, JsonElement> entry : states.entrySet()) {
            if (!validStates.contains(entry.getKey()) || !entry.getValue().isJsonObject()) {
                throw new IllegalArgumentException("Invalid UI component state '" + entry.getKey() + "'");
            }
            parseStyle(entry.getValue().getAsJsonObject(), base, tokens);
        }
    }

    private static void flattenTokens(JsonObject source, String prefix, Map<String, JsonElement> result) {
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            if (entry.getValue().isJsonObject()) {
                flattenTokens(entry.getValue().getAsJsonObject(), key, result);
            } else {
                result.put(key, entry.getValue().deepCopy());
            }
        }
    }

    private static JsonElement resolveToken(JsonElement value, Map<String, JsonElement> tokens,
            Set<String> resolving) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            String text = value.getAsString();
            if (text.startsWith("$")) {
                String name = text.substring(1);
                JsonElement token = tokens.get(name);
                if (token == null) {
                    throw new IllegalArgumentException("Unknown UI token '" + name + "'");
                }
                if (!resolving.add(name)) {
                    throw new IllegalArgumentException("Circular UI token reference involving '" + name + "'");
                }
                JsonElement resolved = resolveToken(token, tokens, resolving);
                resolving.remove(name);
                return resolved;
            }
        }
        return value;
    }

    private static String string(JsonObject object, String key, String fallback, Map<String, JsonElement> tokens) {
        JsonElement value = object.get(key);
        return value == null ? fallback : resolveToken(value, tokens, new HashSet<>()).getAsString();
    }

    private static int integer(JsonObject object, String key, int fallback, Map<String, JsonElement> tokens) {
        JsonElement value = object.get(key);
        return value == null ? fallback : resolveToken(value, tokens, new HashSet<>()).getAsInt();
    }

    private static int color(JsonObject root, JsonObject colors, String key, int fallback,
            Map<String, JsonElement> tokens) {
        JsonElement value = colors.has(key) ? colors.get(key) : root.get(key);
        if (value == null) {
            return fallback;
        }
        if (key.equals("border") && !colors.has(key) && value.isJsonObject()) {
            return fallback;
        }
        JsonElement resolved = resolveToken(value, tokens, new HashSet<>());
        if (resolved.isJsonPrimitive() && resolved.getAsJsonPrimitive().isNumber()) {
            return resolved.getAsInt();
        }
        String css = resolved.getAsString();
        try {
            return FranklyUiStyle.parseCssColor(css);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Invalid UI style colour '" + css + "'", exception);
        }
    }

    public enum ComponentState {
        IDLE, HOVER, FOCUSED, PRESSED, DISABLED, SELECTED, EXPANDED, INVALID, LOADING;

        public static ComponentState interactionState(boolean active, boolean hovered, boolean focused) {
            if (!active) {
                return DISABLED;
            }
            if (focused) {
                return FOCUSED;
            }
            return hovered ? HOVER : IDLE;
        }

        private String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    static record ResolvedTheme(FranklyUiStyle style, Map<String, JsonElement> tokens, JsonObject components) {
    }
}
