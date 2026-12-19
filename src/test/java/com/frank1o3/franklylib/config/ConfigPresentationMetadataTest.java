package com.frank1o3.franklylib.config;

import com.google.gson.JsonObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ConfigPresentationMetadataTest {

    @Test
    public void exposesPresentationMetadataWithoutWritingItToConfigJson() {
        ConfigSchema schema = ConfigSchema.of(PresentedConfig.class);
        ConfigFieldEntry entry = schema.entries().get(0);

        assertEquals("dampening", entry.id());
        assertEquals("mymod.settings.dampening", entry.displayName());
        assertEquals("mymod.settings.dampening.description", entry.description());
        assertEquals("physics", entry.category());
        assertEquals("movement", entry.subcategory());
        assertEquals(12, entry.order());
        assertEquals("mymod:slider", entry.widget());
        assertEquals("mymod.settings.dampening.tooltip", entry.tooltip());
        assertEquals("blocks", entry.unit());
        assertTrue(entry.restartRequired());
        assertTrue(entry.readOnly());

        JsonObject saved = schema.serialize(new PresentedConfig());
        assertEquals(2.0, saved.get("dampening").getAsDouble(), 0.0001);
        assertFalse(saved.has("category"));
        assertFalse(saved.has("widget"));
    }

    @Test
    public void defaultsDisplayNameToJsonId() {
        ConfigFieldEntry entry = ConfigSchema.of(DefaultMetadataConfig.class).entries().get(0);

        assertEquals("enabled", entry.displayName());
        assertEquals("", entry.description());
        assertFalse(entry.restartRequired());
        assertFalse(entry.readOnly());
    }

    public static final class PresentedConfig {
        @ConfigEntry(
                id = "dampening",
                comment = "Controls movement response",
                displayName = "mymod.settings.dampening",
                description = "mymod.settings.dampening.description",
                category = "physics",
                subcategory = "movement",
                order = 12,
                widget = "mymod:slider",
                tooltip = "mymod.settings.dampening.tooltip",
                unit = "blocks",
                restartRequired = true,
                readOnly = true)
        @Range(min = 0, max = 10)
        public double value = 2.0;
    }

    public static final class DefaultMetadataConfig {
        @ConfigEntry public boolean enabled = true;
    }
}
