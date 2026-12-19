package com.frank1o3.franklylib.config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class ConfigValidationTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void annotationsValidateLoadedFieldsAndClampRangesRecursively() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("config.json");
        FranklyConfigHolder<ValidatedConfig> holder = newHolder(path);
        try {
            Files.writeString(path, """
                    {
                      "amount": 12,
                      "name": "a string that is too long",
                      "token": "123",
                      "tags": [],
                      "restrictedTags": ["a", "UPPER"],
                      "choice": "MEDIUM",
                      "levels": [8, 2]
                    }
                    """);

            holder.forceReload();

            assertTrue(holder.lastValidationResult().hasIssues());
            assertFalse(holder.lastValidationResult().isValid());
            assertEquals(10, holder.get().amount);
            assertEquals("default", holder.get().name);
            assertEquals("alpha", holder.get().token);
            assertEquals(List.of("default"), holder.get().tags);
            assertEquals(List.of("valid"), holder.get().restrictedTags);
            assertEquals(Choice.SMALL, holder.get().choice);
            assertEquals(List.of(5, 2), holder.get().levels);
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void programmaticUpdatesClampRangesAndRejectInvalidFieldsAtomically() throws Exception {
        FranklyConfigHolder<ValidatedConfig> holder = newHolder(
                temporaryFolder.getRoot().toPath().resolve("config.json"));
        try {
            holder.update(config -> {
                config.amount = 99;
                config.ratio = Double.POSITIVE_INFINITY;
                return config;
            });

            assertEquals(10, holder.get().amount);
            assertEquals(1.0, holder.get().ratio, 0.0);
            assertEquals(ConfigValidationIssue.Action.CLAMPED, holder.lastValidationResult().issues().getFirst().action());
            long validRevision = holder.currentRevision();

            ConfigValidationException exception = assertThrows(ConfigValidationException.class,
                    () -> holder.update(config -> {
                        config.name = "far too long";
                        return config;
                    }));

            assertFalse(exception.result().isValid());
            assertEquals("default", holder.get().name);
            assertEquals(validRevision, holder.currentRevision());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void crossFieldValidatorRejectsUpdateAndRestoresPreviousConfig() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("cross-field.json");
        FranklyConfigHolder<IntervalConfig> holder = FranklyConfigHolder
                .builder(IntervalConfig.class, IntervalConfig::new)
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .validator(config -> {
                    if (config.minimum > config.maximum) {
                        return ConfigValidationResult.rejected(config, "minimum", config.minimum,
                                "minimum must not exceed maximum");
                    }
                    if (config.minimum < 0) {
                        int previous = config.minimum;
                        config.minimum = 0;
                        return ConfigValidationResult.normalized(config, "minimum", previous, 0,
                                "minimum was normalized to zero");
                    }
                    return ConfigValidationResult.valid(config);
                })
                .build();
        try {
            holder.update(config -> {
                config.minimum = -2;
                return config;
            });
            assertEquals(0, holder.get().minimum);
            assertEquals(ConfigValidationIssue.Action.NORMALIZED,
                    holder.lastValidationResult().issues().getFirst().action());
            long validRevision = holder.currentRevision();
            ConfigValidationException exception = assertThrows(ConfigValidationException.class,
                    () -> holder.update(config -> {
                        config.minimum = 10;
                        config.maximum = 4;
                        return config;
                    }));

            assertEquals(0, holder.get().minimum);
            assertEquals(5, holder.get().maximum);
            assertEquals(validRevision, holder.currentRevision());
            assertEquals("minimum must not exceed maximum", exception.result().issues().getFirst().message());

            Files.writeString(path, "{\"minimum\": 10, \"maximum\": 4}");
            holder.forceReload();
            assertEquals(0, holder.get().minimum);
            assertEquals(5, holder.get().maximum);
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void nonFiniteNumbersAreRejectedAndSchemaConstraintErrorsAreExplicit() throws Exception {
        FranklyConfigHolder<ValidatedConfig> holder = newHolder(
                temporaryFolder.getRoot().toPath().resolve("finite.json"));
        try {
            ConfigValidationException exception = assertThrows(ConfigValidationException.class,
                    () -> holder.update(config -> {
                        config.unbounded = Double.NaN;
                        return config;
                    }));
            assertEquals(2.0, holder.get().unbounded, 0.0);
            assertTrue(exception.result().issues().getFirst().message().contains("NaN"));
        } finally {
            holder.flushAndClose();
        }

        assertThrows(ConfigSchemaException.class, () -> ConfigSchema.of(InvalidAnnotationConfig.class));
        assertThrows(ConfigValidationException.class, () -> FranklyConfigHolder
                .builder(InvalidDefaultConfig.class, InvalidDefaultConfig::new)
                .path(temporaryFolder.getRoot().toPath().resolve("invalid-default.json"))
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build());
    }

    @Test
    public void nestedAndCollectionElementConstraintsAreValidatedOnUpdate() throws Exception {
        FranklyConfigHolder<NestedConfig> holder = FranklyConfigHolder
                .builder(NestedConfig.class, NestedConfig::new)
                .path(temporaryFolder.getRoot().toPath().resolve("nested.json"))
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            ConfigValidationException exception = assertThrows(ConfigValidationException.class,
                    () -> holder.update(config -> {
                        config.children.getFirst().name = "too long";
                        return config;
                    }));

            assertFalse(exception.result().isValid());
            assertEquals("valid", holder.get().children.getFirst().name);
        } finally {
            holder.flushAndClose();
        }
    }

    private static FranklyConfigHolder<ValidatedConfig> newHolder(Path path) {
        return FranklyConfigHolder.builder(ValidatedConfig.class, ValidatedConfig::new)
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
    }

    public enum Choice {
        SMALL,
        MEDIUM,
        LARGE
    }

    public static final class ValidatedConfig {
        @ConfigEntry @Range(min = 0, max = 10) public int amount = 2;
        @ConfigEntry @Range(min = 0, max = 1) public double ratio = 0.5;
        @ConfigEntry @StringLength(min = 2, max = 8) public String name = "default";
        @ConfigEntry @Matches("[a-z]+") public String token = "alpha";
        @ConfigEntry @Size(min = 1, max = 2) public List<String> tags = new ArrayList<>(List.of("default"));
        @ConfigEntry @StringLength(min = 2, max = 8) @Matches("[a-z]+")
        public List<String> restrictedTags = new ArrayList<>(List.of("valid"));
        @ConfigEntry @AllowedValues({ "SMALL", "LARGE" }) public Choice choice = Choice.SMALL;
        @ConfigEntry @Range(min = 0, max = 5) public List<Integer> levels = new ArrayList<>(List.of(1));
        @ConfigEntry public double unbounded = 2.0;
    }

    public static final class IntervalConfig {
        @ConfigEntry public int minimum = 1;
        @ConfigEntry public int maximum = 5;
    }

    public static final class NestedConfig {
        @ConfigEntry public List<NestedChild> children = new ArrayList<>(List.of(new NestedChild()));
    }

    public static final class NestedChild {
        @ConfigEntry @StringLength(min = 2, max = 6) public String name = "valid";
    }

    public static final class InvalidAnnotationConfig {
        @ConfigEntry @Matches("[") public String value = "valid";
    }

    public static final class InvalidDefaultConfig {
        @ConfigEntry @StringLength(min = 2) public String value = "x";
    }
}
