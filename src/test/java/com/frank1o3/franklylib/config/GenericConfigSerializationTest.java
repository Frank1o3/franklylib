package com.frank1o3.franklylib.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class GenericConfigSerializationTest {

    @Test
    public void nestedGenericValuesRoundTrip() {
        GenericConfig source = new GenericConfig();
        source.names = new ArrayList<>(List.of("Ada", "Lin"));
        source.names.add(null);
        source.presets.put("starter", List.of(1, 2, 3));
        source.presets.put("advanced", List.of(8, 13));
        source.sorted.addAll(List.of(5, 1, 3));
        source.queue.addAll(List.of("first", "second"));
        source.tags.addAll(List.of("first", "second"));
        source.indexed.put(42, "answer");
        source.labels = new String[] { "left", null, "right" };
        source.bytes = new byte[] { 1, 2, 127 };
        source.primitiveValues = new int[] { -2, 0, 9 };
        source.selected = Optional.of(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"));
        source.absent = Optional.empty();
        source.uuid = UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479");
        source.directory = Path.of("profiles", "current");
        source.nullable = null;
        NestedConfig nested = new NestedConfig();
        nested.value = 12;
        source.nested.add(nested);

        ConfigSchema schema = ConfigSchema.of(GenericConfig.class);
        JsonObject json = schema.serialize(source);
        GenericConfig result = (GenericConfig) schema.mergeFromJson(json, new GenericConfig(), ignored -> { });

        assertEquals(source.names, result.names);
        assertEquals(source.presets, result.presets);
        assertEquals(new TreeSet<>(List.of(1, 3, 5)), result.sorted);
        assertEquals(List.of("first", "second"), new ArrayList<>(result.queue));
        assertEquals(List.of("first", "second"), new ArrayList<>(result.tags));
        assertEquals(source.indexed, result.indexed);
        assertArrayEquals(source.labels, result.labels);
        assertArrayEquals(source.bytes, result.bytes);
        assertArrayEquals(source.primitiveValues, result.primitiveValues);
        assertEquals(source.selected, result.selected);
        assertEquals(Optional.empty(), result.absent);
        assertEquals(source.uuid, result.uuid);
        assertEquals(source.directory, result.directory);
        assertNull(result.nullable);
        assertEquals(12, result.nested.getFirst().value);
    }

    @Test
    public void genericCustomHandlerCanBeRegisteredByTypeToken() {
        ConfigValueHandlers.register(new ConfigTypeToken<Box<String>>() { }, new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Box<String> value) {
                return new JsonPrimitive(value.value());
            }

            @Override
            public Box<String> fromJson(JsonElement json) {
                if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                    throw new ConfigValueException("Expected a string box");
                }
                return new Box<>(json.getAsString());
            }

            @Override
            public Box<String> clamp(Box<String> value, ConfigFieldEntry entry) {
                return value;
            }
        });

        ConfigSchema schema = ConfigSchema.of(BoxConfig.class);
        BoxConfig source = new BoxConfig();
        source.box = new Box<>("registered");
        BoxConfig result = (BoxConfig) schema.mergeFromJson(schema.serialize(source), new BoxConfig(), ignored -> { });

        assertEquals(source.box, result.box);
    }

    @Test
    public void rawAndUnresolvedGenericFieldsFailWithUsefulSchemaErrors() {
        ConfigSchemaException rawError = assertThrows(ConfigSchemaException.class,
                () -> ConfigSchema.of(RawCollectionConfig.class));
        ConfigSchemaException wildcardError = assertThrows(ConfigSchemaException.class,
                () -> ConfigSchema.of(WildcardCollectionConfig.class));

        assertTrue(rawError.getMessage().contains("Raw generic config type"));
        assertTrue(wildcardError.getMessage().contains("Unresolved generic config type"));
    }

    @Test
    public void integerMapKeysAndNullMapValuesRoundTrip() {
        ConfigSchema schema = ConfigSchema.of(MapConfig.class);
        MapConfig source = new MapConfig();
        source.values.put(7, null);
        source.values.put(12, "dozen");

        JsonObject json = schema.serialize(source);
        MapConfig result = (MapConfig) schema.mergeFromJson(json, new MapConfig(), ignored -> { });

        assertEquals(source.values, result.values);
    }

    @Test
    public void invalidCollectionElementPreservesPreviousCollectionAndWarns() {
        ConfigSchema schema = ConfigSchema.of(GenericConfig.class);
        GenericConfig fallback = new GenericConfig();
        fallback.names.add("preserved");
        JsonObject json = new JsonObject();
        JsonArray values = new JsonArray();
        values.add(new JsonPrimitive(123));
        json.add("names", values);

        List<String> warnings = new ArrayList<>();
        GenericConfig result = (GenericConfig) schema.mergeFromJson(json, fallback, warnings::add);

        assertEquals(List.of("preserved"), result.names);
        assertEquals(1, warnings.size());
    }

    public static final class GenericConfig {
        @ConfigEntry public List<String> names = new ArrayList<>();
        @ConfigEntry public Map<String, List<Integer>> presets = new LinkedHashMap<>();
        @ConfigEntry public SortedSet<Integer> sorted = new TreeSet<>();
        @ConfigEntry public Queue<String> queue = new LinkedList<>();
        @ConfigEntry public Set<String> tags = new LinkedHashSet<>();
        @ConfigEntry public Map<Integer, String> indexed = new LinkedHashMap<>();
        @ConfigEntry public String[] labels = {};
        @ConfigEntry public byte[] bytes = {};
        @ConfigEntry public int[] primitiveValues = {};
        @ConfigEntry public Optional<UUID> selected = Optional.empty();
        @ConfigEntry public Optional<Integer> absent = Optional.empty();
        @ConfigEntry public UUID uuid = UUID.randomUUID();
        @ConfigEntry public Path directory = Path.of(".");
        @ConfigEntry public String nullable = "default";
        @ConfigEntry public List<NestedConfig> nested = new ArrayList<>();
    }

    public static final class NestedConfig {
        @ConfigEntry public int value = 1;
    }

    public record Box<T>(T value) {
    }

    public static final class BoxConfig {
        @ConfigEntry public Box<String> box = new Box<>("default");
    }

    public static final class RawCollectionConfig {
        @ConfigEntry @SuppressWarnings("rawtypes") public List values = new ArrayList();
    }

    public static final class WildcardCollectionConfig {
        @ConfigEntry public List<?> values = List.of();
    }

    public static final class MapConfig {
        @ConfigEntry public Map<Integer, String> values = new LinkedHashMap<>();
    }
}
