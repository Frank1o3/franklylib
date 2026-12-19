package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import com.google.gson.JsonElement;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The reflected, cached schema for one config class: every
 * {@code @ConfigEntry} member it declares, in declaration order, plus enough
 * information to serialize/deserialize/reconstruct instances of it.
 *
 * <p>
 * Built once per {@code Class<T>} (scanning is not free — {@code setAccessible}
 * and annotation lookups run once, then every {@link FranklyConfigHolder} for
 * that type reuses the same schema instance).
 */
public final class ConfigSchema {

    private static final Map<Class<?>, ConfigSchema> CACHE = new ConcurrentHashMap<>();
    private static final ThreadLocal<Set<Class<?>>> BUILDING = ThreadLocal.withInitial(HashSet::new);

    private final Class<?> type;
    private final boolean isRecord;
    private final List<ConfigFieldEntry> entries;
    private final Constructor<?> recordConstructor; // null unless isRecord

    private ConfigSchema(Class<?> type, boolean isRecord, List<ConfigFieldEntry> entries,
            Constructor<?> recordConstructor) {
        this.type = type;
        this.isRecord = isRecord;
        this.entries = entries;
        this.recordConstructor = recordConstructor;
    }

    public Class<?> type() {
        return type;
    }

    public boolean isRecord() {
        return isRecord;
    }

    Object newDefaultInstance() {
        if (isRecord) {
            RecordComponent[] components = type.getRecordComponents();
            Object[] arguments = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                arguments[i] = primitiveDefault(components[i].getType());
            }
            return reconstructRecord(arguments);
        }
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new ConfigSchemaException("Nested config type " + type.getName()
                    + " needs an accessible no-argument constructor or a custom value handler", exception);
        }
    }

    private static Object primitiveDefault(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0.0f;
        if (type == double.class) return 0.0d;
        throw new IllegalArgumentException("Unsupported primitive type " + type.getName());
    }

    public List<ConfigFieldEntry> entries() {
        return entries;
    }

    /**
     * Returns the cached schema for {@code type}, building and caching it on
     * first use.
     *
     * @throws ConfigSchemaException if {@code type} has no {@code @ConfigEntry}
     *                                members, a cyclic nested group, or a
     *                                member type with neither a registered
     *                                {@link ConfigValueHandler} nor its own
     *                                {@code @ConfigEntry} members.
     */
    public static ConfigSchema of(Class<?> type) {
        ConfigSchema cached = CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        Set<Class<?>> building = BUILDING.get();
        if (!building.add(type)) {
            throw new ConfigSchemaException("Cyclic nested config schema detected involving " + type.getName());
        }
        try {
            ConfigSchema built = build(type);
            CACHE.put(type, built);
            return built;
        } finally {
            building.remove(type);
        }
    }

    // -------------------------------------------------------------------
    // Building
    // -------------------------------------------------------------------

    private static ConfigSchema build(Class<?> type) {
        List<ConfigFieldEntry> entries = new ArrayList<>();

        if (type.isRecord()) {
            RecordComponent[] components = type.getRecordComponents();
            Class<?>[] paramTypes = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                paramTypes[i] = components[i].getType();
            }
            Constructor<?> canonical;
            try {
                canonical = type.getDeclaredConstructor(paramTypes);
                canonical.setAccessible(true);
            } catch (NoSuchMethodException e) {
                throw new ConfigSchemaException("No canonical constructor found for record " + type.getName(), e);
            }

            for (RecordComponent component : components) {
                ConfigEntry annotation = component.getAnnotation(ConfigEntry.class);
                if (annotation == null) {
                    throw new ConfigSchemaException("Record component '" + component.getName() + "' in "
                            + type.getName() + " is missing @ConfigEntry. Every record component must be annotated.");
                }
                Method accessorMethod = component.getAccessor();
                entries.add(buildEntry(annotation, component, component.getName(), component.getGenericType(),
                        new RecordComponentAccessor(accessorMethod)));
            }

            if (entries.isEmpty()) {
                throw new ConfigSchemaException(
                        "Record " + type.getName() + " has no components");
            }
            return new ConfigSchema(type, true, List.copyOf(entries), canonical);
        }

        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            ConfigEntry annotation = field.getAnnotation(ConfigEntry.class);
            if (annotation == null) {
                continue;
            }

            ConfigAccessor accessor;
            if (Modifier.isPublic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers())) {
                accessor = new FieldAccessor(field);
            } else {
                Method getter = findGetter(type, field.getName());
                Method setter = findSetter(type, field.getName(), field.getType());
                accessor = (getter != null && setter != null)
                        ? new PropertyAccessor(getter, setter)
                        : new FieldAccessor(field); // fall back to raw reflection on the private field
            }

            entries.add(buildEntry(annotation, field, field.getName(), field.getGenericType(), accessor));
        }

        if (entries.isEmpty()) {
            throw new ConfigSchemaException("No @ConfigEntry members found on " + type.getName()
                    + " (checked fields; for records, annotate the record components instead)");
        }
        return new ConfigSchema(type, false, List.copyOf(entries), null);
    }

    private static ConfigFieldEntry buildEntry(ConfigEntry annotation, AnnotatedElement source, String memberName,
            Type genericType, ConfigAccessor accessor) {
        Class<?> declaredType = ConfigValueHandlers.rawType(genericType);
        String id = annotation.id().isBlank() ? memberName : annotation.id();

        Range range = source.getAnnotation(Range.class);
        double min = range != null ? range.min() : Double.NEGATIVE_INFINITY;
        double max = range != null ? range.max() : Double.POSITIVE_INFINITY;
        if (range != null && (Double.isNaN(min) || Double.isNaN(max) || min > max)) {
            throw new ConfigSchemaException("Invalid @Range bounds on '" + memberName + "'");
        }

        StringLength stringLength = source.getAnnotation(StringLength.class);
        if (stringLength != null) {
            requireBounds(memberName, "@StringLength", stringLength.min(), stringLength.max());
            if (constraintLeafType(genericType) != String.class) {
                throw new ConfigSchemaException("@StringLength requires String values on entry '" + memberName + "'");
            }
        }

        Matches matches = source.getAnnotation(Matches.class);
        Pattern pattern = null;
        if (matches != null) {
            if (constraintLeafType(genericType) != String.class) {
                throw new ConfigSchemaException("@Matches requires String values on entry '" + memberName + "'");
            }
            try {
                pattern = Pattern.compile(matches.value(), matches.flags());
            } catch (PatternSyntaxException exception) {
                throw new ConfigSchemaException("Invalid @Matches expression on '" + memberName + "'", exception);
            }
        }

        Size size = source.getAnnotation(Size.class);
        if (size != null) {
            requireBounds(memberName, "@Size", size.min(), size.max());
            if (!(Collection.class.isAssignableFrom(declaredType) || Map.class.isAssignableFrom(declaredType)
                    || declaredType.isArray())) {
                throw new ConfigSchemaException("@Size requires a collection, map, or array entry '" + memberName + "'");
            }
        }

        AllowedValues allowed = source.getAnnotation(AllowedValues.class);
        Set<String> allowedValues = null;
        if (allowed != null) {
            Class<?> leafType = constraintLeafType(genericType);
            if (!(leafType == String.class || leafType.isEnum())) {
                throw new ConfigSchemaException("@AllowedValues requires String or enum values on entry '"
                        + memberName + "'");
            }
            if (allowed.value().length == 0) {
                throw new ConfigSchemaException("@AllowedValues cannot be empty on '" + memberName + "'");
            }
            try {
                allowedValues = Set.of(allowed.value());
            } catch (IllegalArgumentException exception) {
                throw new ConfigSchemaException("@AllowedValues contains duplicates on '" + memberName + "'",
                        exception);
            }
        }

        ConfigAlias aliasAnnotation = source.getAnnotation(ConfigAlias.class);
        List<String> aliases = aliasAnnotation != null ? List.of(aliasAnnotation.value()) : List.of();

        ConfigValueHandler<Object> handler = ConfigValueHandlers.forType(genericType);
        ConfigSchema nested = null;
        if (handler == null) {
            try {
                nested = ConfigSchema.of(declaredType);
            } catch (ConfigSchemaException nestedFailure) {
                throw new ConfigSchemaException("No ConfigValueHandler and no nested @ConfigEntry schema for '"
                        + memberName + "' (type " + declaredType.getName() + "). Register a handler via "
                        + "ConfigValueHandlers.register(...), or annotate that type's own fields.", nestedFailure);
            }
        }

        return new ConfigFieldEntry(id, annotation.comment(), annotation.displayName(), annotation.description(),
                annotation.category(), annotation.subcategory(), annotation.order(), annotation.widget(),
                annotation.tooltip(), annotation.unit(), annotation.restartRequired(), annotation.readOnly(),
                annotation.sync(), aliases, declaredType, genericType, range, stringLength, pattern, size,
                allowedValues, min, max, nested, handler, accessor);
    }

    private static void requireBounds(String memberName, String constraint, int min, int max) {
        if (min < 0 || max < min) {
            throw new ConfigSchemaException("Invalid " + constraint + " bounds on '" + memberName + "'");
        }
    }

    private static Class<?> constraintLeafType(Type type) {
        while (true) {
            Class<?> raw = ConfigValueHandlers.rawType(type);
            if (raw.isArray()) {
                type = raw.getComponentType();
            } else if (type instanceof GenericArrayType arrayType) {
                type = arrayType.getGenericComponentType();
            } else if (type instanceof ParameterizedType parameterized) {
                Type[] arguments = parameterized.getActualTypeArguments();
                if (Collection.class.isAssignableFrom(raw) || raw == Optional.class) {
                    type = arguments[0];
                } else if (Map.class.isAssignableFrom(raw)) {
                    type = arguments[1];
                } else {
                    return raw;
                }
            } else {
                return raw;
            }
        }
    }

    private static Method findGetter(Class<?> type, String fieldName) {
        String capitalized = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        for (String prefix : new String[] { "get", "is" }) {
            try {
                Method m = type.getDeclaredMethod(prefix + capitalized);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                // try the next convention
            }
        }
        // bare-name convention, e.g. size()/petite() as already used elsewhere in this codebase
        try {
            Method m = type.getDeclaredMethod(fieldName);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Method findSetter(Class<?> type, String fieldName, Class<?> fieldType) {
        String capitalized = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        try {
            Method m = type.getDeclaredMethod("set" + capitalized, fieldType);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    // -------------------------------------------------------------------
    // Serialization helpers used by FranklyConfigHolder
    // -------------------------------------------------------------------

    JsonObject serialize(Object instance) {
        return serialize(instance, true);
    }

    JsonObject serializeSynchronized(Object instance) {
        return serialize(instance, false);
    }

    boolean hasSynchronizedEntries() {
        return entries.stream().anyMatch(entry -> entry.sync()
                || (entry.isNestedGroup() && entry.nestedSchema().hasSynchronizedEntries()));
    }

    private JsonObject serialize(Object instance, boolean includeAll) {
        JsonObject root = new JsonObject();
        for (ConfigFieldEntry entry : entries) {
            boolean includeEntry = includeAll || entry.sync();
            Object value = entry.accessor().get(instance);
            if (entry.isNestedGroup()) {
                if (includeEntry) {
                    root.add(entry.id(), value == null ? JsonNull.INSTANCE : entry.nestedSchema().serialize(value, true));
                } else if (value != null && entry.nestedSchema().hasSynchronizedEntries()) {
                    JsonObject nested = entry.nestedSchema().serialize(value, false);
                    if (!nested.isEmpty()) {
                        root.add(entry.id(), nested);
                    }
                }
            } else if (includeEntry) {
                root.add(entry.id(), value == null ? JsonNull.INSTANCE : entry.handler().toJson(value));
            }
        }
        return root;
    }

    JsonObject filterSynchronizedJson(JsonObject input) {
        JsonObject filtered = new JsonObject();
        for (ConfigFieldEntry entry : entries) {
            if (!input.has(entry.id())) {
                continue;
            }
            JsonElement value = input.get(entry.id());
            if (entry.sync()) {
                filtered.add(entry.id(), value.deepCopy());
            } else if (entry.isNestedGroup() && value != null && value.isJsonObject()) {
                JsonObject nested = entry.nestedSchema().filterSynchronizedJson(value.getAsJsonObject());
                if (!nested.isEmpty()) {
                    filtered.add(entry.id(), nested);
                }
            }
        }
        return filtered;
    }

    Object valueAtPath(Object instance, List<String> path) {
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("Config entry path cannot be empty");
        }
        ConfigFieldEntry entry = findEntry(path.getFirst());
        Object value = entry.accessor().get(instance);
        if (path.size() == 1) {
            return value;
        }
        if (!entry.isNestedGroup()) {
            throw new IllegalArgumentException("Config entry '" + entry.id() + "' is not a nested group");
        }
        if (value == null) {
            return null;
        }
        return entry.nestedSchema().valueAtPath(value, path.subList(1, path.size()));
    }

    Object withValueAtPath(Object instance, List<String> path, Object value) {
        return withValueAtPath(instance, path, value, null);
    }

    Object withValueAtPath(Object instance, List<String> path, Object value, Object fallback) {
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("Config entry path cannot be empty");
        }
        ConfigFieldEntry entry = findEntry(path.getFirst());
        JsonObject root = serialize(instance);
        JsonElement jsonValue;
        if (path.size() > 1) {
            if (!entry.isNestedGroup()) {
                throw new IllegalArgumentException("Config entry '" + entry.id() + "' is not a nested group");
            }
            Object nestedValue = entry.accessor().get(instance);
            Object nestedFallback = fallback == null ? null : entry.accessor().get(fallback);
            if (nestedValue == null) {
                nestedValue = nestedFallback == null
                        ? entry.nestedSchema().newDefaultInstance()
                        : entry.nestedSchema().copyInstance(nestedFallback);
            }
            Object updated = entry.nestedSchema().withValueAtPath(nestedValue,
                    path.subList(1, path.size()), value, nestedFallback);
            jsonValue = entry.nestedSchema().serialize(updated);
        } else if (entry.isNestedGroup()) {
            requireCompatibleValue(entry.type(), value, entry.id());
            jsonValue = value == null ? JsonNull.INSTANCE : entry.nestedSchema().serialize(value);
        } else {
            requireCompatibleValue(entry.type(), value, entry.id());
            jsonValue = value == null ? JsonNull.INSTANCE : entry.handler().toJson(value);
        }
        root.add(entry.id(), jsonValue);
        List<String> warnings = new ArrayList<>();
        Object updated = mergeFromJson(root, instance, warnings::add);
        if (!warnings.isEmpty()) {
            throw new ConfigValueException("Could not update config entry '" + String.join(".", path)
                    + "': " + String.join("; ", warnings));
        }
        return updated;
    }

    private Object copyInstance(Object instance) {
        return mergeFromJson(serialize(instance), newDefaultInstance(), message -> {
            throw new ConfigValueException("Could not copy nested config: " + message);
        });
    }

    private ConfigFieldEntry findEntry(String id) {
        return entries.stream()
                .filter(entry -> entry.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown config entry '" + id + "'"));
    }

    private static void requireCompatibleValue(Class<?> declaredType, Object value, String id) {
        if (value == null) {
            return;
        }
        Class<?> boxedType = declaredType.isPrimitive() ? switch (declaredType.getName()) {
            case "boolean" -> Boolean.class;
            case "byte" -> Byte.class;
            case "short" -> Short.class;
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "float" -> Float.class;
            case "double" -> Double.class;
            case "char" -> Character.class;
            default -> declaredType;
        } : declaredType;
        if (!boxedType.isInstance(value)) {
            throw new IllegalArgumentException("Value for config entry '" + id + "' must be "
                    + declaredType.getTypeName());
        }
    }

    /**
     * Reads {@code root} against this schema, falling back per-entry to the
     * matching value on {@code fallback} whenever a key is missing or
     * invalid. Mutable (non-record) types are updated in place on
     * {@code fallback} and the same reference is returned. Records are
     * rebuilt via {@link #reconstructRecord} since they can't be mutated.
     */
    Object mergeFromJson(JsonObject root, Object fallback, ConfigWarnSink warnings) {
        return mergeFromJsonValidated(root, fallback, warnings).value();
    }

    ConfigValidationResult<Object> mergeFromJsonValidated(JsonObject root, Object fallback, ConfigWarnSink warnings) {
        List<ConfigValidationIssue> issues = new ArrayList<>();
        Object value = mergeFromJson(root, fallback, warnings, "", issues);
        return new ConfigValidationResult<>(value, issues);
    }

    private Object mergeFromJson(JsonObject root, Object fallback, ConfigWarnSink warnings, String prefix,
            List<ConfigValidationIssue> issues) {
        if (isRecord) {
            Object[] args = new Object[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                args[i] = resolveEntryValue(entries.get(i), root, fallback, warnings, prefix, issues);
            }
            return reconstructRecord(args);
        }

        for (ConfigFieldEntry entry : entries) {
            Object resolved = resolveEntryValue(entry, root, fallback, warnings, prefix, issues);
            entry.accessor().set(fallback, resolved);
        }
        return fallback;
    }

    /**
     * Validates and normalizes an instance in place. Invalid fields are restored
     * from a matching {@code fallback}; range corrections are applied and
     * reported. A rejected result may still contain field-level restorations,
     * so callers should not commit it unless {@link ConfigValidationResult#isValid()}
     * returns {@code true}.
     */
    public ConfigValidationResult<Object> validate(Object candidate, Object fallback) {
        if (candidate == null || !type.isInstance(candidate)
                || (fallback != null && !type.isInstance(fallback))) {
            return ConfigValidationResult.rejected(candidate, type.getName(), candidate,
                    "Candidate and fallback must be instances of " + type.getTypeName());
        }
        List<ConfigValidationIssue> issues = new ArrayList<>();
        Object effectiveFallback = fallback != null ? fallback : newDefaultInstance();
        Object validated = validateInstance(candidate, effectiveFallback, "", issues);
        return new ConfigValidationResult<>(validated, issues);
    }

    private Object validateInstance(Object candidate, Object fallback, String prefix,
            List<ConfigValidationIssue> issues) {
        if (candidate == null) {
            return null;
        }
        Object[] recordArguments = isRecord ? new Object[entries.size()] : null;
        for (int i = 0; i < entries.size(); i++) {
            ConfigFieldEntry entry = entries.get(i);
            String field = prefix.isEmpty() ? entry.id() : prefix + "." + entry.id();
            Object value = entry.accessor().get(candidate);
            Object previous = fallback == null ? null : entry.accessor().get(fallback);
            Object resolved;
            if (value == null) {
                resolved = null;
            } else if (entry.isNestedGroup()) {
                Object nestedFallback = previous != null ? previous : entry.nestedSchema().newDefaultInstance();
                resolved = entry.nestedSchema().validateInstance(value, nestedFallback, field, issues);
            } else {
                try {
                    resolved = validateFieldValue(entry, value);
                    if (!Objects.deepEquals(value, resolved)) {
                        issues.add(new ConfigValidationIssue(field, value,
                                "Value was clamped to the configured range",
                                ConfigValidationIssue.Action.CLAMPED, resolved));
                    }
                    validateDeclaredConstraints(entry, resolved);
                    resolved = validateNestedValues(entry.genericType(), resolved, previous, field, issues);
                } catch (ConfigValueException exception) {
                    resolved = previous;
                    issues.add(new ConfigValidationIssue(field, value, exception.getMessage(),
                            ConfigValidationIssue.Action.RESTORED_PREVIOUS, previous));
                }
            }
            if (isRecord) {
                recordArguments[i] = resolved;
            } else {
                entry.accessor().set(candidate, resolved);
            }
        }
        return isRecord ? reconstructRecord(recordArguments) : candidate;
    }

    private static Object validateNestedValues(Type valueType, Object value, Object previous, String field,
            List<ConfigValidationIssue> issues) {
        if (value == null) {
            return null;
        }
        Class<?> rawType = ConfigValueHandlers.rawType(valueType);
        if (rawType == Optional.class && valueType instanceof ParameterizedType parameterized) {
            Optional<?> optional = (Optional<?>) value;
            Object oldValue = previous instanceof Optional<?> oldOptional ? oldOptional.orElse(null) : null;
            Object normalized = optional.isEmpty() ? null
                    : validateNestedValues(parameterized.getActualTypeArguments()[0], optional.get(), oldValue, field,
                            issues);
            return Optional.ofNullable(normalized);
        }
        if (Collection.class.isAssignableFrom(rawType) && valueType instanceof ParameterizedType parameterized) {
            Type elementType = parameterized.getActualTypeArguments()[0];
            Collection<Object> result = ConfigValueHandlers.newCollection(valueType);
            java.util.Iterator<?> oldValues = previous instanceof Collection<?> oldCollection
                    ? oldCollection.iterator() : java.util.Collections.emptyIterator();
            for (Object element : (Collection<?>) value) {
                Object oldValue = oldValues.hasNext() ? oldValues.next() : null;
                Object normalized = validateNestedValues(elementType, element, oldValue, field, issues);
                try {
                    result.add(normalized);
                } catch (ClassCastException | NullPointerException exception) {
                    throw new ConfigValueException("Nested value is not supported by " + valueType.getTypeName(),
                            exception);
                }
            }
            return result;
        }
        if (Map.class.isAssignableFrom(rawType) && valueType instanceof ParameterizedType parameterized) {
            Type nestedType = parameterized.getActualTypeArguments()[1];
            Map<Object, Object> result = ConfigValueHandlers.newMap(valueType);
            Map<?, ?> oldValues = previous instanceof Map<?, ?> oldMap ? oldMap : Map.of();
            for (Map.Entry<?, ?> element : ((Map<?, ?>) value).entrySet()) {
                Object key = element.getKey();
                Object normalized = validateNestedValues(nestedType, element.getValue(), oldValues.get(key),
                        field + "[" + key + "]", issues);
                try {
                    result.put(key, normalized);
                } catch (ClassCastException | NullPointerException exception) {
                    throw new ConfigValueException("Nested value is not supported by " + valueType.getTypeName(),
                            exception);
                }
            }
            return result;
        }
        if (rawType.isArray() || valueType instanceof GenericArrayType) {
            Type componentType = valueType instanceof GenericArrayType genericArray
                    ? genericArray.getGenericComponentType()
                    : rawType.getComponentType();
            Class<?> componentClass = ConfigValueHandlers.rawType(componentType);
            int length = Array.getLength(value);
            Object result = Array.newInstance(componentClass, length);
            for (int i = 0; i < length; i++) {
                Object oldValue = previous != null && previous.getClass().isArray()
                        && i < Array.getLength(previous) ? Array.get(previous, i) : null;
                Object normalized = validateNestedValues(componentType, Array.get(value, i), oldValue,
                        field + "[" + i + "]", issues);
                try {
                    Array.set(result, i, normalized);
                } catch (IllegalArgumentException exception) {
                    throw new ConfigValueException("Nested value is not supported by " + componentType.getTypeName(),
                            exception);
                }
            }
            return result;
        }
        if (rawType.isEnum() || ConfigValueHandlers.hasRegisteredHandler(valueType)) {
            return value;
        }
        ConfigSchema nested = ConfigSchema.of(rawType);
        Object nestedFallback = previous != null ? previous : nested.newDefaultInstance();
        return nested.validateInstance(value, nestedFallback, field, issues);
    }

    private static Object validateFieldValue(ConfigFieldEntry entry, Object value) {
        if (value instanceof Number number) {
            double numeric = number.doubleValue();
            if (Double.isNaN(numeric)) {
                throw new ConfigValueException("NaN is not a valid numeric value");
            }
            if (Double.isInfinite(numeric) && entry.range() == null) {
                throw new ConfigValueException("Infinite values require a finite @Range bound");
            }
        }
        Object clamped = entry.handler().clamp(value, entry);
        validateFiniteNestedValues(entry.genericType(), clamped);
        return clamped;
    }

    private static void validateDeclaredConstraints(ConfigFieldEntry entry, Object value) {
        if (value == null) {
            return;
        }
        validateValueConstraints(entry, entry.genericType(), value);
        if (entry.size() != null) {
            int size = value instanceof Collection<?> collection ? collection.size()
                    : value instanceof Map<?, ?> map ? map.size()
                    : Array.getLength(value);
            if (size < entry.size().min() || size > entry.size().max()) {
                throw new ConfigValueException("Size must be between " + entry.size().min()
                        + " and " + entry.size().max());
            }
        }
    }

    private static void validateValueConstraints(ConfigFieldEntry entry, Type valueType, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String text) {
            if (entry.stringLength() != null) {
                int length = text.codePointCount(0, text.length());
                if (length < entry.stringLength().min() || length > entry.stringLength().max()) {
                    throw new ConfigValueException("String length must be between " + entry.stringLength().min()
                            + " and " + entry.stringLength().max());
                }
            }
            if (entry.pattern() != null && !entry.pattern().matcher(text).matches()) {
                throw new ConfigValueException("String does not match the required pattern");
            }
            validateAllowedValue(entry, text);
        } else if (value instanceof Enum<?> enumValue) {
            validateAllowedValue(entry, enumValue.name());
        } else if (value instanceof Collection<?> collection) {
            Type elementType = valueArgument(valueType, 0);
            for (Object element : collection) {
                validateValueConstraints(entry, elementType, element);
            }
        } else if (value instanceof Map<?, ?> map) {
            Type keyType = valueArgument(valueType, 0);
            Type mapValueType = valueArgument(valueType, 1);
            for (Map.Entry<?, ?> element : map.entrySet()) {
                validateValueConstraints(entry, keyType, element.getKey());
                validateValueConstraints(entry, mapValueType, element.getValue());
            }
        } else if (value.getClass().isArray()) {
            Type componentType = valueType instanceof GenericArrayType genericArray
                    ? genericArray.getGenericComponentType()
                    : ConfigValueHandlers.rawType(valueType).getComponentType();
            for (int i = 0; i < Array.getLength(value); i++) {
                validateValueConstraints(entry, componentType, Array.get(value, i));
            }
        } else if (value instanceof Optional<?> optional && optional.isPresent()) {
            validateValueConstraints(entry, valueArgument(valueType, 0), optional.get());
        }
    }

    private static void validateAllowedValue(ConfigFieldEntry entry, String selected) {
        if (entry.allowedValues() != null) {
            if (!entry.allowedValues().contains(selected)) {
                throw new ConfigValueException("Value '" + selected + "' is not in the allowed values "
                        + entry.allowedValues());
            }
        }
    }

    private static Type valueArgument(Type type, int index) {
        if (type instanceof ParameterizedType parameterized) {
            return parameterized.getActualTypeArguments()[index];
        }
        if (type instanceof GenericArrayType arrayType) {
            return arrayType.getGenericComponentType();
        }
        if (type instanceof Class<?> rawType && rawType.isArray()) {
            return rawType.getComponentType();
        }
        return Object.class;
    }

    private static void validateFiniteNestedValues(Type type, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof Number number) {
            if (!Double.isFinite(number.doubleValue())) {
                throw new ConfigValueException("A numeric config value must be finite");
            }
        } else if (value instanceof Optional<?> optional && optional.isPresent()) {
            validateFiniteNestedValues(valueArgument(type, 0), optional.get());
        } else if (value instanceof Collection<?> collection) {
            Type elementType = valueArgument(type, 0);
            for (Object element : collection) {
                validateFiniteNestedValues(elementType, element);
            }
        } else if (value instanceof Map<?, ?> map) {
            Type keyType = valueArgument(type, 0);
            Type mapValueType = valueArgument(type, 1);
            for (Map.Entry<?, ?> element : map.entrySet()) {
                validateFiniteNestedValues(keyType, element.getKey());
                validateFiniteNestedValues(mapValueType, element.getValue());
            }
        } else if (value.getClass().isArray()) {
            Type componentType = valueTypeComponent(type);
            for (int i = 0; i < Array.getLength(value); i++) {
                validateFiniteNestedValues(componentType, Array.get(value, i));
            }
        }
    }

    private static Type valueTypeComponent(Type type) {
        if (type instanceof GenericArrayType genericArray) {
            return genericArray.getGenericComponentType();
        }
        if (type instanceof Class<?> rawType && rawType.isArray()) {
            return rawType.getComponentType();
        }
        return Object.class;
    }

    private Object resolveEntryValue(ConfigFieldEntry entry, JsonObject root, Object fallbackOwner,
            ConfigWarnSink warnings, String prefix, List<ConfigValidationIssue> issues) {
        String field = prefix.isEmpty() ? entry.id() : prefix + "." + entry.id();
        com.google.gson.JsonElement json = findJsonForEntry(entry, root);
        Object previous = entry.accessor().get(fallbackOwner);

        if (json == null) {
            return previous;
        }
        if (json.isJsonNull()) {
            if (entry.type().isPrimitive()) {
                warnings.warn("Field '" + entry.id() + "' is null for primitive type; keeping previous value");
                issues.add(new ConfigValidationIssue(field, null, "Null is not valid for a primitive field",
                        ConfigValidationIssue.Action.RESTORED_PREVIOUS, previous));
                return previous;
            }
            if (entry.isNestedGroup() || entry.type() != java.util.Optional.class) {
                return null;
            }
        }

        try {
            if (entry.isNestedGroup()) {
                if (json.isJsonNull()) {
                    return null;
                }
                if (!json.isJsonObject()) {
                    throw new ConfigValueException("Expected an object for nested group '" + entry.id() + "'");
                }
                Object nestedFallback = previous != null ? previous : entry.nestedSchema().newDefaultInstance();
                return entry.nestedSchema().mergeFromJson(json.getAsJsonObject(), nestedFallback, warnings, field,
                        issues);
            }
            Object value = entry.handler().fromJson(json, previous);
            Object normalized = validateFieldValue(entry, value);
            validateDeclaredConstraints(entry, normalized);
            if (!Objects.deepEquals(value, normalized)) {
                warnings.warn("Field '" + field + "' was clamped to its configured range");
                issues.add(new ConfigValidationIssue(field, value, "Value was clamped to the configured range",
                        ConfigValidationIssue.Action.CLAMPED, normalized));
            }
            return normalized;
        } catch (ConfigValueException e) {
            warnings.warn("Field '" + field + "' is invalid (" + e.getMessage() + "); keeping previous value");
            issues.add(new ConfigValidationIssue(field, json, e.getMessage(),
                    ConfigValidationIssue.Action.RESTORED_PREVIOUS, previous));
            return previous;
        }
    }

    private static com.google.gson.JsonElement findJsonForEntry(ConfigFieldEntry entry, JsonObject root) {
        if (root.has(entry.id())) {
            return root.get(entry.id());
        }
        for (String alias : entry.aliases()) {
            if (root.has(alias)) {
                return root.get(alias);
            }
        }
        return null;
    }

    Object reconstructRecord(Object[] args) {
        try {
            return recordConstructor.newInstance(args);
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            throw new ConfigAccessException("Cannot construct record " + type.getName(), e);
        }
    }

    /** Small seam so callers can route warnings to their own logger instead of a static one. */
    interface ConfigWarnSink {
        void warn(String message);
    }
}
