package com.frank1o3.franklylib.client.gui.config;

import net.minecraft.resources.Identifier;

import java.nio.file.Path;
import java.util.UUID;

final class ConfigWidgetValueParser {

    private ConfigWidgetValueParser() {
    }

    static boolean supports(Class<?> type) {
        return type == String.class
                || type == boolean.class || type == Boolean.class
                || type == byte.class || type == Byte.class
                || type == short.class || type == Short.class
                || type == int.class || type == Integer.class
                || type == long.class || type == Long.class
                || type == float.class || type == Float.class
                || type == double.class || type == Double.class
                || type == char.class || type == Character.class
                || type == UUID.class || type == Path.class || type == Identifier.class
                || type.isEnum();
    }

    static Object parse(Class<?> type, String value) {
        if (type == String.class) return value;
        if (type == boolean.class || type == Boolean.class) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                throw new IllegalArgumentException("Expected true or false");
            }
            return Boolean.valueOf(value);
        }
        if (type == byte.class || type == Byte.class) return Byte.valueOf(value);
        if (type == short.class || type == Short.class) return Short.valueOf(value);
        if (type == int.class || type == Integer.class) return Integer.valueOf(value);
        if (type == long.class || type == Long.class) return Long.valueOf(value);
        if (type == float.class || type == Float.class) return Float.valueOf(value);
        if (type == double.class || type == Double.class) return Double.valueOf(value);
        if (type == char.class || type == Character.class) {
            if (value.length() != 1) {
                throw new IllegalArgumentException("Expected exactly one character");
            }
            return value.charAt(0);
        }
        if (type == UUID.class) return UUID.fromString(value);
        if (type == Path.class) return Path.of(value);
        if (type == Identifier.class) {
            Identifier parsed = Identifier.tryParse(value);
            if (parsed == null) {
                throw new IllegalArgumentException("Invalid identifier");
            }
            return parsed;
        }
        if (type.isEnum()) {
            for (Object constant : type.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(value)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("Unknown " + type.getSimpleName() + " value '" + value + "'");
        }
        throw new IllegalArgumentException("No config collection parser for " + type.getTypeName());
    }
}
