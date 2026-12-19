package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.config.ConfigEntry;
import com.frank1o3.franklylib.config.ConfigFieldEntry;
import com.frank1o3.franklylib.config.ConfigSchema;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

public final class ConfigWidgetProviderRegistryTest {

    @Test
    public void selectsDefaultsForCommonScalarTypesAndEnums() {
        ConfigFieldEntry booleanEntry = entry("enabled");
        ConfigFieldEntry numberEntry = entry("amount");
        ConfigFieldEntry enumEntry = entry("mode");

        assertNotNull(ConfigWidgetProviderRegistry.providerFor(booleanEntry));
        assertNotNull(ConfigWidgetProviderRegistry.providerFor(numberEntry));
        assertNotNull(ConfigWidgetProviderRegistry.providerFor(enumEntry));
    }

    @Test
    public void preferredWidgetProviderOverridesTypeDefault() {
        ConfigWidgetProvider custom = context -> null;
        ConfigWidgetProviderRegistry.registerWidget("test:custom", custom);

        assertSame(custom, ConfigWidgetProviderRegistry.providerFor(entry("custom")));
    }

    private static ConfigFieldEntry entry(String id) {
        return ConfigSchema.of(ProviderConfig.class).entries().stream()
                .filter(candidate -> candidate.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    public static final class ProviderConfig {
        @ConfigEntry public boolean enabled = true;
        @ConfigEntry public int amount = 2;
        @ConfigEntry public Mode mode = Mode.FIRST;
        @ConfigEntry(widget = "test:custom") public String custom = "";
    }

    public enum Mode {
        FIRST,
        SECOND
    }
}
