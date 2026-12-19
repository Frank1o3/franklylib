package com.frank1o3.franklylib.config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class ConfigScopeTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void defaultsToCommonAndPreservesAnExplicitScope() {
        Path defaultPath = temporaryFolder.getRoot().toPath().resolve("default.json");
        FranklyConfigHolder<TestConfig> defaultHolder = FranklyConfigHolder
                .builder(TestConfig.class, TestConfig::new)
                .path(defaultPath)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            assertEquals(ConfigScope.COMMON, defaultHolder.scope());
        } finally {
            defaultHolder.flushAndClose();
        }

        Path worldPath = temporaryFolder.getRoot().toPath().resolve("world.json");
        FranklyConfigHolder<TestConfig> worldHolder = FranklyConfigHolder
                .builder(TestConfig.class, TestConfig::new)
                .path(worldPath)
                .scope(ConfigScope.WORLD)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            assertEquals(ConfigScope.WORLD, worldHolder.scope());
        } finally {
            worldHolder.flushAndClose();
        }
    }

    @Test
    public void rejectsNullScope() {
        assertThrows(IllegalArgumentException.class,
                () -> FranklyConfigHolder.builder(TestConfig.class, TestConfig::new).scope(null));
    }

    public static final class TestConfig {
        @ConfigEntry public boolean enabled = true;
    }
}
