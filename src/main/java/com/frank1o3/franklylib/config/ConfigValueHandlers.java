package com.frank1o3.franklylib.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central lookup from a Java type to the {@link ConfigValueHandler} that
 * knows how to read/write/clamp it. Ships handlers for primitive and boxed
 * values, String, enums (resolved dynamically, not pre-registered),
 * {@link Identifier}, {@link UUID}, and {@link Path}, plus recursive handlers
 * for common generic containers.
 *
 * <p>
 * Any other mod can call {@link #register} for its own types before building
 * a {@link FranklyConfigHolder} that uses them — this is what keeps the
 * engine from being hardcoded to whatever types FranklyLib's own mods
 * happen to use.
 */
public final class ConfigValueHandlers {

    private static final Logger LOGGER = LoggerFactory.getLogger("franklylib/config");
    private static final Map<Type, ConfigValueHandler<Object>> HANDLERS = new ConcurrentHashMap<>();

    private ConfigValueHandlers() {
    }

    /** Registers (or overrides) the handler used for {@code type}. */
    public static <T> void register(Class<T> type, ConfigValueHandler<T> handler) {
        if (type == null || handler == null) {
            throw new IllegalArgumentException("type and handler are required");
        }
        // Field.get and method invocation always box primitive values. Class.cast,
        // however, does not unbox: boolean.class.cast(Boolean.TRUE) throws a
        // ClassCastException. Normalize primitive tokens to their boxed class at
        // this boundary so primitive and wrapper config fields share a handler.
        Class<?> valueType = boxedType(type);
        register(type, valueType, handler);
    }

    /** Registers or overrides a handler for a complete generic type. */
    public static <T> void register(ConfigTypeToken<T> type, ConfigValueHandler<T> handler) {
        if (type == null || handler == null) {
            throw new IllegalArgumentException("type and handler are required");
        }
        register(type.type(), type.rawType(), handler);
    }

    private static <T> void register(Type type, Class<?> valueType, ConfigValueHandler<T> handler) {
        if (type == null || handler == null) {
            throw new IllegalArgumentException("type and handler are required");
        }
        HANDLERS.put(type, new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                return handler.toJson(castValue(valueType, value));
            }

            @Override
            public Object fromJson(JsonElement json) {
                return handler.fromJson(json);
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                return handler.fromJson(json, castValue(valueType, fallback));
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                return handler.clamp(castValue(valueType, value), entry);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T castValue(Class<?> type, Object value) {
        return (T) type.cast(value);
    }

    private static Class<?> boxedType(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) return Boolean.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        if (type == short.class) return Short.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == float.class) return Float.class;
        if (type == double.class) return Double.class;
        if (type == void.class) return Void.class;
        throw new IllegalArgumentException("Unknown primitive type: " + type);
    }

    /**
     * Returns the handler for {@code type}, or {@code null} if none is
     * registered and {@code type} isn't an enum. A {@code null} result
     * signals the caller (schema building) to try treating the field as a
     * nested group of its own {@code @ConfigEntry} members instead.
     */
    public static ConfigValueHandler<Object> forType(Class<?> type) {
        return forType((Type) type);
    }

    /** Resolves a handler using the complete declared type, including type arguments. */
    public static ConfigValueHandler<Object> forType(Type type) {
        if (type == null) {
            throw new IllegalArgumentException("type cannot be null");
        }
        ConfigValueHandler<Object> direct = HANDLERS.get(type);
        if (direct != null) {
            return direct;
        }
        if (type instanceof Class<?> rawType) {
            if (rawType.isEnum()) {
                return enumHandler(rawType);
            }
            if (rawType.isArray()) {
                return arrayHandler(rawType.getComponentType());
            }
            if (Collection.class.isAssignableFrom(rawType) || Map.class.isAssignableFrom(rawType)
                    || rawType == Optional.class) {
                throw new ConfigSchemaException("Raw generic config type " + rawType.getTypeName()
                        + " is unsupported; declare its type arguments, for example List<String>");
            }
            return null;
        }
        if (type instanceof ParameterizedType parameterized) {
            Class<?> rawType = rawType(parameterized.getRawType());
            ConfigValueHandler<Object> rawHandler = HANDLERS.get(rawType);
            if (rawHandler != null) {
                return rawHandler;
            }
            Type[] arguments = parameterized.getActualTypeArguments();
            if (rawType == Optional.class) {
                return optionalHandler(type, arguments[0]);
            }
            if (Map.class.isAssignableFrom(rawType)) {
                return mapHandler(type, rawType, arguments[0], arguments[1]);
            }
            if (Collection.class.isAssignableFrom(rawType)) {
                return collectionHandler(type, rawType, arguments[0]);
            }
            return nestedObjectHandler(type);
        }
        if (type instanceof GenericArrayType arrayType) {
            return arrayHandler(arrayType.getGenericComponentType());
        }
        if (type instanceof TypeVariable<?> || type instanceof WildcardType) {
            throw new ConfigSchemaException("Unresolved generic config type " + type.getTypeName()
                    + "; use a concrete type or register a handler for it");
        }
        throw new ConfigSchemaException("Unsupported reflective config type " + type.getTypeName());
    }

    static Class<?> rawType(Type type) {
        if (type instanceof Class<?> rawType) {
            return rawType;
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> rawType) {
            return rawType;
        }
        if (type instanceof GenericArrayType arrayType) {
            return Array.newInstance(rawType(arrayType.getGenericComponentType()), 0).getClass();
        }
        throw new ConfigSchemaException("Cannot resolve raw class for generic type " + type.getTypeName());
    }

    private static ConfigValueHandler<Object> valueHandler(Type type) {
        ConfigValueHandler<Object> handler = forType(type);
        return handler != null ? handler : nestedObjectHandler(type);
    }

    static boolean hasRegisteredHandler(Type type) {
        if (HANDLERS.containsKey(type)) {
            return true;
        }
        return type instanceof ParameterizedType parameterized
                && HANDLERS.containsKey(parameterized.getRawType());
    }

    static Collection<Object> newCollection(Type type) {
        return newCollection(collectionImplementation(rawType(type)));
    }

    static Map<Object, Object> newMap(Type type) {
        return newMap(mapImplementation(rawType(type)));
    }

    private static Object decodeValue(JsonElement json, Type type, ConfigValueHandler<Object> handler,
            Object fallback) {
        if (json.isJsonNull()) {
            if (rawType(type).isPrimitive()) {
                throw new ConfigValueException("Null is not valid for primitive type " + type.getTypeName());
            }
        }
        return handler.fromJson(json, fallback);
    }

    private static ConfigValueHandler<Object> nestedObjectHandler(Type type) {
        Class<?> rawType = rawType(type);
        ConfigSchema schema = ConfigSchema.of(rawType);
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                if (value == null) {
                    return JsonNull.INSTANCE;
                }
                if (!rawType.isInstance(value)) {
                    throw new IllegalArgumentException("Expected " + type.getTypeName() + ", got "
                            + value.getClass().getTypeName());
                }
                return schema.serialize(value);
            }

            @Override
            public Object fromJson(JsonElement json) {
                return fromJson(json, null);
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonObject()) {
                    throw new ConfigValueException("Expected an object for " + type.getTypeName());
                }
                Object initial = fallback != null && rawType.isInstance(fallback)
                        ? fallback : schema.newDefaultInstance();
                return schema.mergeFromJson(json.getAsJsonObject(), initial,
                        message -> LOGGER.warn("[{}] {}", type.getTypeName(), message));
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                return value;
            }
        };
    }

    private static ConfigValueHandler<Object> collectionHandler(Type fullType, Class<?> rawType, Type elementType) {
        ConfigValueHandler<Object> elementHandler = valueHandler(elementType);
        Class<?> implementation = collectionImplementation(rawType);
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                if (value == null) {
                    return JsonNull.INSTANCE;
                }
                if (!(value instanceof Collection<?> collection)) {
                    throw new IllegalArgumentException("Expected a collection for " + fullType.getTypeName());
                }
                JsonArray array = new JsonArray();
                for (Object element : collection) {
                    array.add(element == null ? JsonNull.INSTANCE : elementHandler.toJson(element));
                }
                return array;
            }

            @Override
            public Object fromJson(JsonElement json) {
                return fromJson(json, null);
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonArray()) {
                    throw new ConfigValueException("Expected an array for " + fullType.getTypeName());
                }
                Collection<Object> result = newCollection(implementation);
                List<?> previous = fallback instanceof Collection<?> collection
                        ? new ArrayList<>(collection) : null;
                JsonArray values = json.getAsJsonArray();
                for (int i = 0; i < values.size(); i++) {
                    Object oldValue = previous != null && i < previous.size() ? previous.get(i) : null;
                    addCollectionElement(result,
                            decodeValue(values.get(i), elementType, elementHandler, oldValue), fullType);
                }
                return result;
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                if (value == null) {
                    return null;
                }
                Collection<Object> result = newCollection(implementation);
                for (Object element : (Collection<?>) value) {
                    addCollectionElement(result,
                            element == null ? null : elementHandler.clamp(element, entry), fullType);
                }
                return result;
            }
        };
    }

    private static void addCollectionElement(Collection<Object> collection, Object value, Type fullType) {
        try {
            collection.add(value);
        } catch (ClassCastException | NullPointerException exception) {
            throw new ConfigValueException("Value is not supported by collection " + fullType.getTypeName(),
                    exception);
        }
    }

    private static Class<?> collectionImplementation(Class<?> rawType) {
        if (!rawType.isInterface() && !Modifier.isAbstract(rawType.getModifiers())) {
            requireNoArgumentConstructor(rawType, "collection");
            if (!Collection.class.isAssignableFrom(rawType)) {
                throw new ConfigSchemaException(rawType.getTypeName() + " is not a Collection");
            }
            return rawType;
        }

        Class<?> implementation = SortedSet.class.isAssignableFrom(rawType) ? TreeSet.class
                : Set.class.isAssignableFrom(rawType) ? LinkedHashSet.class
                : Queue.class.isAssignableFrom(rawType) ? LinkedList.class
                : ArrayList.class;
        if (!rawType.isAssignableFrom(implementation)) {
            throw new ConfigSchemaException("No default collection implementation for " + rawType.getTypeName()
                    + "; register a custom handler");
        }
        return implementation;
    }

    private static Collection<Object> newCollection(Class<?> implementation) {
        try {
            Constructor<?> constructor = implementation.getDeclaredConstructor();
            constructor.setAccessible(true);
            @SuppressWarnings("unchecked")
            Collection<Object> result = (Collection<Object>) constructor.newInstance();
            return result;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new ConfigValueException("Could not instantiate collection " + implementation.getTypeName(),
                    exception);
        }
    }

    private static ConfigValueHandler<Object> mapHandler(Type fullType, Class<?> rawType, Type keyType,
            Type valueType) {
        ConfigValueHandler<Object> keyHandler = valueHandler(keyType);
        ConfigValueHandler<Object> valueHandler = valueHandler(valueType);
        Class<?> implementation = mapImplementation(rawType);
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                if (value == null) {
                    return JsonNull.INSTANCE;
                }
                if (!(value instanceof Map<?, ?> map)) {
                    throw new IllegalArgumentException("Expected a map for " + fullType.getTypeName());
                }
                JsonObject object = new JsonObject();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() == null) {
                        throw new IllegalArgumentException("Null map keys are unsupported for " + fullType.getTypeName());
                    }
                    JsonElement encodedKey = keyHandler.toJson(entry.getKey());
                    if (!encodedKey.isJsonPrimitive()) {
                        throw new IllegalArgumentException("Map key handler for " + keyType.getTypeName()
                                + " must produce a JSON primitive");
                    }
                    String property = encodedKey.getAsString();
                    if (object.has(property)) {
                        throw new IllegalArgumentException("Map keys collide after JSON encoding: " + property);
                    }
                    Object mapValue = entry.getValue();
                    object.add(property, mapValue == null ? JsonNull.INSTANCE : valueHandler.toJson(mapValue));
                }
                return object;
            }

            @Override
            public Object fromJson(JsonElement json) {
                return fromJson(json, null);
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonObject()) {
                    throw new ConfigValueException("Expected an object for " + fullType.getTypeName());
                }
                Map<Object, Object> result = newMap(implementation);
                Map<?, ?> previous = fallback instanceof Map<?, ?> map ? map : null;
                for (Map.Entry<String, JsonElement> property : json.getAsJsonObject().entrySet()) {
                    Object key = decodeMapKey(property.getKey(), keyType, keyHandler);
                    if (result.containsKey(key)) {
                        throw new ConfigValueException("Map keys collide after decoding for " + fullType.getTypeName());
                    }
                    Object oldValue = previous == null ? null : previous.get(key);
                    putMapValue(result, key, decodeValue(property.getValue(), valueType, valueHandler, oldValue),
                            fullType);
                }
                return result;
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                if (value == null) {
                    return null;
                }
                Map<Object, Object> result = newMap(implementation);
                for (Map.Entry<?, ?> item : ((Map<?, ?>) value).entrySet()) {
                    Object itemValue = item.getValue();
                    putMapValue(result, item.getKey(),
                            itemValue == null ? null : valueHandler.clamp(itemValue, entry), fullType);
                }
                return result;
            }
        };
    }

    private static void putMapValue(Map<Object, Object> map, Object key, Object value, Type fullType) {
        try {
            map.put(key, value);
        } catch (ClassCastException | NullPointerException exception) {
            throw new ConfigValueException("Key is not supported by map " + fullType.getTypeName(), exception);
        }
    }

    private static Class<?> mapImplementation(Class<?> rawType) {
        if (!rawType.isInterface() && !Modifier.isAbstract(rawType.getModifiers())) {
            requireNoArgumentConstructor(rawType, "map");
            if (!Map.class.isAssignableFrom(rawType)) {
                throw new ConfigSchemaException(rawType.getTypeName() + " is not a Map");
            }
            return rawType;
        }

        Class<?> implementation = SortedMap.class.isAssignableFrom(rawType) ? TreeMap.class : LinkedHashMap.class;
        if (!rawType.isAssignableFrom(implementation)) {
            throw new ConfigSchemaException("No default map implementation for " + rawType.getTypeName()
                    + "; register a custom handler");
        }
        return implementation;
    }

    private static Map<Object, Object> newMap(Class<?> implementation) {
        try {
            Constructor<?> constructor = implementation.getDeclaredConstructor();
            constructor.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<Object, Object> result = (Map<Object, Object>) constructor.newInstance();
            return result;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new ConfigValueException("Could not instantiate map " + implementation.getTypeName(), exception);
        }
    }

    private static void requireNoArgumentConstructor(Class<?> rawType, String kind) {
        try {
            Constructor<?> constructor = rawType.getDeclaredConstructor();
            if (!constructor.trySetAccessible()) {
                throw new ConfigSchemaException("No accessible no-argument constructor for " + kind + " "
                        + rawType.getTypeName());
            }
        } catch (NoSuchMethodException exception) {
            throw new ConfigSchemaException("Concrete " + kind + " type " + rawType.getTypeName()
                    + " needs a no-argument constructor or a custom handler", exception);
        }
    }

    private static Object decodeMapKey(String key, Type keyType, ConfigValueHandler<Object> handler) {
        Class<?> rawType = boxedType(rawType(keyType));
        JsonElement json = new JsonPrimitive(key);
        if (Number.class.isAssignableFrom(rawType)) {
            try {
                json = new JsonPrimitive(new BigDecimal(key));
            } catch (NumberFormatException exception) {
                throw new ConfigValueException("Invalid numeric map key '" + key + "'", exception);
            }
        } else if (rawType == Boolean.class) {
            if (!key.equals("true") && !key.equals("false")) {
                throw new ConfigValueException("Invalid boolean map key '" + key + "'");
            }
            json = new JsonPrimitive(Boolean.parseBoolean(key));
        }
        Object decoded = handler.fromJson(json);
        if (decoded == null) {
            throw new ConfigValueException("Map key handler returned null for '" + key + "'");
        }
        return decoded;
    }

    private static ConfigValueHandler<Object> optionalHandler(Type fullType, Type elementType) {
        ConfigValueHandler<Object> elementHandler = valueHandler(elementType);
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                if (value == null) {
                    return JsonNull.INSTANCE;
                }
                Optional<?> optional = (Optional<?>) value;
                return optional.isEmpty() ? JsonNull.INSTANCE : elementHandler.toJson(optional.get());
            }

            @Override
            public Object fromJson(JsonElement json) {
                return fromJson(json, Optional.empty());
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                if (json.isJsonNull()) {
                    return Optional.empty();
                }
                Object oldValue = fallback instanceof Optional<?> optional ? optional.orElse(null) : null;
                Object value = decodeValue(json, elementType, elementHandler, oldValue);
                return Optional.ofNullable(value);
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                Optional<?> optional = (Optional<?>) value;
                if (optional.isEmpty()) {
                    return optional;
                }
                return Optional.ofNullable(elementHandler.clamp(optional.get(), entry));
            }
        };
    }

    private static ConfigValueHandler<Object> arrayHandler(Type componentType) {
        ConfigValueHandler<Object> elementHandler = valueHandler(componentType);
        Class<?> componentClass = rawType(componentType);
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                if (value == null) {
                    return JsonNull.INSTANCE;
                }
                if (!value.getClass().isArray()) {
                    throw new IllegalArgumentException("Expected an array for " + componentType.getTypeName() + "[]");
                }
                JsonArray result = new JsonArray();
                for (int i = 0; i < Array.getLength(value); i++) {
                    Object element = Array.get(value, i);
                    result.add(element == null ? JsonNull.INSTANCE : elementHandler.toJson(element));
                }
                return result;
            }

            @Override
            public Object fromJson(JsonElement json) {
                return fromJson(json, null);
            }

            @Override
            public Object fromJson(JsonElement json, Object fallback) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonArray()) {
                    throw new ConfigValueException("Expected an array for " + componentType.getTypeName() + "[]");
                }
                JsonArray values = json.getAsJsonArray();
                Object result = Array.newInstance(componentClass, values.size());
                for (int i = 0; i < values.size(); i++) {
                    Object previous = fallback != null && fallback.getClass().isArray()
                            && i < Array.getLength(fallback) ? Array.get(fallback, i) : null;
                    Object value = decodeValue(values.get(i), componentType, elementHandler, previous);
                    try {
                        Array.set(result, i, value);
                    } catch (IllegalArgumentException exception) {
                        throw new ConfigValueException("Invalid array value for " + componentType.getTypeName(),
                                exception);
                    }
                }
                return result;
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                if (value == null) {
                    return null;
                }
                int length = Array.getLength(value);
                Object result = Array.newInstance(componentClass, length);
                for (int i = 0; i < length; i++) {
                    Object element = Array.get(value, i);
                    Object clamped = element == null ? null : elementHandler.clamp(element, entry);
                    try {
                        Array.set(result, i, clamped);
                    } catch (IllegalArgumentException exception) {
                        throw new ConfigValueException("Invalid array value for " + componentType.getTypeName(),
                                exception);
                    }
                }
                return result;
            }
        };
    }

    // -------------------------------------------------------------------
    // Built-ins
    // -------------------------------------------------------------------

    private static final ConfigValueHandler<Double> DOUBLE = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Double value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Double fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsDouble();
        }

        @Override
        public Double clamp(Double value, ConfigFieldEntry entry) {
            return Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Float> FLOAT = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Float value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Float fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsFloat();
        }

        @Override
        public Float clamp(Float value, ConfigFieldEntry entry) {
            return (float) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Integer> INT = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Integer value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Integer fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsInt();
        }

        @Override
        public Integer clamp(Integer value, ConfigFieldEntry entry) {
            return (int) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Long> LONG = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Long value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Long fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsLong();
        }

        @Override
        public Long clamp(Long value, ConfigFieldEntry entry) {
            return (long) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Byte> BYTE = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Byte value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Byte fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsByte();
        }

        @Override
        public Byte clamp(Byte value, ConfigFieldEntry entry) {
            return (byte) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Short> SHORT = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Short value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Short fromJson(JsonElement json) {
            requireNumber(json);
            return json.getAsShort();
        }

        @Override
        public Short clamp(Short value, ConfigFieldEntry entry) {
            return (short) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Character> CHARACTER = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Character value) {
            return new JsonPrimitive(value.toString());
        }

        @Override
        public Character fromJson(JsonElement json) {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()
                    || json.getAsString().length() != 1) {
                throw new ConfigValueException("Expected a single-character string, got " + json);
            }
            return json.getAsString().charAt(0);
        }

        @Override
        public Character clamp(Character value, ConfigFieldEntry entry) {
            return (char) Math.max(entry.min(), Math.min(entry.max(), value));
        }
    };

    private static final ConfigValueHandler<Boolean> BOOL = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Boolean value) {
            return new JsonPrimitive(value);
        }

        @Override
        public Boolean fromJson(JsonElement json) {
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isBoolean()) {
                throw new ConfigValueException("Expected a boolean, got " + json);
            }
            return json.getAsBoolean();
        }

        @Override
        public Boolean clamp(Boolean value, ConfigFieldEntry entry) {
            return value;
        }
    };

    private static final ConfigValueHandler<String> STRING = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(String value) {
            return new JsonPrimitive(value == null ? "" : value);
        }

        @Override
        public String fromJson(JsonElement json) {
            if (json.isJsonNull()) {
                return null;
            }
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                throw new ConfigValueException("Expected a string, got " + json);
            }
            return json.getAsString();
        }

        @Override
        public String clamp(String value, ConfigFieldEntry entry) {
            return value;
        }
    };

    private static final ConfigValueHandler<Identifier> IDENTIFIER = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Identifier value) {
            return new JsonPrimitive(value == null ? "" : value.toString());
        }

        @Override
        public Identifier fromJson(JsonElement json) {
            if (json.isJsonNull()) {
                return null;
            }
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                throw new ConfigValueException("Expected an identifier string, got " + json);
            }
            Identifier parsed = Identifier.tryParse(json.getAsString());
            if (parsed == null) {
                throw new ConfigValueException("Not a valid identifier: " + json.getAsString());
            }
            return parsed;
        }

        @Override
        public Identifier clamp(Identifier value, ConfigFieldEntry entry) {
            return value;
        }
    };

    private static final ConfigValueHandler<UUID> UUID_HANDLER = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(UUID value) {
            return new JsonPrimitive(value.toString());
        }

        @Override
        public UUID fromJson(JsonElement json) {
            if (json.isJsonNull()) {
                return null;
            }
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                throw new ConfigValueException("Expected a UUID string, got " + json);
            }
            try {
                return UUID.fromString(json.getAsString());
            } catch (IllegalArgumentException exception) {
                throw new ConfigValueException("Invalid UUID: " + json.getAsString(), exception);
            }
        }

        @Override
        public UUID clamp(UUID value, ConfigFieldEntry entry) {
            return value;
        }
    };

    private static final ConfigValueHandler<Path> PATH_HANDLER = new ConfigValueHandler<>() {
        @Override
        public JsonElement toJson(Path value) {
            return new JsonPrimitive(value.toString());
        }

        @Override
        public Path fromJson(JsonElement json) {
            if (json.isJsonNull()) {
                return null;
            }
            if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                throw new ConfigValueException("Expected a path string, got " + json);
            }
            try {
                return Path.of(json.getAsString());
            } catch (IllegalArgumentException exception) {
                throw new ConfigValueException("Invalid path: " + json.getAsString(), exception);
            }
        }

        @Override
        public Path clamp(Path value, ConfigFieldEntry entry) {
            return value;
        }
    };

    private static ConfigValueHandler<Object> enumHandler(Class<?> enumType) {
        return new ConfigValueHandler<>() {
            @Override
            public JsonElement toJson(Object value) {
                return new JsonPrimitive(((Enum<?>) value).name());
            }

            @Override
            public Object fromJson(JsonElement json) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) {
                    throw new ConfigValueException("Expected an enum name string, got " + json);
                }
                for (Object constant : enumType.getEnumConstants()) {
                    Enum<?> enumConstant = (Enum<?>) constant;
                    if (enumConstant.name().equals(json.getAsString())) {
                        return enumConstant;
                    }
                }
                throw new ConfigValueException(
                        "Unknown constant '" + json.getAsString() + "' for enum " + enumType.getSimpleName());
            }

            @Override
            public Object clamp(Object value, ConfigFieldEntry entry) {
                return value;
            }
        };
    }

    private static void requireNumber(JsonElement json) {
        if (!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) {
            throw new ConfigValueException("Expected a number, got " + json);
        }
    }

    static {
        register(Double.class, DOUBLE);
        register(double.class, DOUBLE);
        register(Float.class, FLOAT);
        register(float.class, FLOAT);
        register(Integer.class, INT);
        register(int.class, INT);
        register(Long.class, LONG);
        register(long.class, LONG);
        register(Byte.class, BYTE);
        register(byte.class, BYTE);
        register(Short.class, SHORT);
        register(short.class, SHORT);
        register(Character.class, CHARACTER);
        register(char.class, CHARACTER);
        register(Boolean.class, BOOL);
        register(boolean.class, BOOL);
        register(String.class, STRING);
        register(Identifier.class, IDENTIFIER);
        register(UUID.class, UUID_HANDLER);
        register(Path.class, PATH_HANDLER);
    }
}
