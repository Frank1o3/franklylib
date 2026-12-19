package com.frank1o3.franklylib.config;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

/**
 * Captures a complete reflective type for registering a custom handler.
 *
 * <pre>{@code
 * ConfigTypeToken<List<String>> type = new ConfigTypeToken<>() {};
 * }</pre>
 *
 * @param <T> the captured type
 */
public abstract class ConfigTypeToken<T> {

    private final Type type;

    protected ConfigTypeToken() {
        Type parent = getClass().getGenericSuperclass();
        if (!(parent instanceof ParameterizedType parameterized)) {
            throw new IllegalStateException("ConfigTypeToken must be created with a concrete type parameter");
        }
        this.type = parameterized.getActualTypeArguments()[0];
    }

    private ConfigTypeToken(Type type) {
        this.type = type;
    }

    public static <T> ConfigTypeToken<T> of(Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("type cannot be null");
        }
        return new ConfigTypeToken<>(type) {};
    }

    public final Type type() {
        return type;
    }

    public final Class<?> rawType() {
        return ConfigValueHandlers.rawType(type);
    }
}
