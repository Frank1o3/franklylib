package com.frank1o3.franklylib.config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ConcurrentModificationException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class ConfigEditSessionTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void editsNestedDraftWithoutChangingHolderUntilApply() {
        FranklyConfigHolder<MutableConfig> holder = createHolder("apply.json");
        try {
            ConfigEditSession<MutableConfig> edit = holder.beginEdit();
            List<String> nestedValuePath = List.of("display", "scale");

            edit.set(nestedValuePath, 2.5);

            assertTrue(edit.isDirty());
            assertEquals(1.0, holder.get().display.scale, 0.0001);
            assertEquals(2.5, (Double) edit.value(nestedValuePath), 0.0001);
            assertTrue(edit.validate().isValid());
            edit.apply();

            assertEquals(2.5, holder.get().display.scale, 0.0001);
            assertTrue(holder.isDirty());
            assertTrue(edit.isClosed());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void discardAndResetKeepLiveConfigUnchanged() {
        FranklyConfigHolder<MutableConfig> holder = createHolder("discard.json");
        try {
            ConfigEditSession<MutableConfig> edit = holder.beginEdit();
            List<String> valuePath = List.of("display", "scale");
            edit.set(valuePath, 3.0);
            edit.reset(valuePath);

            assertFalse(edit.isDirty());
            edit.discard();
            assertEquals(1.0, holder.get().display.scale, 0.0001);
            assertFalse(holder.isDirty());
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void applyRejectsAStaleDraft() {
        FranklyConfigHolder<MutableConfig> holder = createHolder("conflict.json");
        try {
            ConfigEditSession<MutableConfig> edit = holder.beginEdit();
            edit.set(List.of("display", "scale"), 2.0);
            holder.update(config -> {
                config.enabled = false;
                return config;
            });

            assertThrows(ConcurrentModificationException.class, edit::apply);
            assertEquals(1.0, holder.get().display.scale, 0.0001);
            assertFalse(holder.get().enabled);
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void supportsEditingRecordComponents() {
        FranklyConfigHolder<RecordConfig> holder = FranklyConfigHolder.builder(RecordConfig.class,
                () -> new RecordConfig(1, new DisplayRecord(1.0)))
                .path(temporaryFolder.getRoot().toPath().resolve("record.json"))
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            ConfigEditSession<RecordConfig> edit = holder.beginEdit();
            edit.set(List.of("display", "scale"), 2.25);
            edit.apply();

            assertEquals(2.25, holder.get().display().scale(), 0.0001);
        } finally {
            holder.flushAndClose();
        }
    }

    @Test
    public void editingChildOfNullNestedGroupUsesDeclaredDefaults() throws Exception {
        Path path = temporaryFolder.getRoot().toPath().resolve("null-nested-record.json");
        Files.writeString(path, "{\"display\":null}");
        FranklyConfigHolder<NullableRecordConfig> holder = FranklyConfigHolder.builder(NullableRecordConfig.class,
                () -> new NullableRecordConfig(new NullableDisplayRecord(1.5, "default-mode")))
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
        try {
            ConfigEditSession<NullableRecordConfig> edit = holder.beginEdit();
            edit.set(List.of("display", "scale"), 2.25);
            edit.apply();

            assertEquals(2.25, holder.get().display().scale(), 0.0001);
            assertEquals("default-mode", holder.get().display().mode());
        } finally {
            holder.flushAndClose();
        }
    }

    private FranklyConfigHolder<MutableConfig> createHolder(String fileName) {
        Path path = temporaryFolder.getRoot().toPath().resolve(fileName);
        return FranklyConfigHolder.builder(MutableConfig.class, MutableConfig::new)
                .path(path)
                .autosaveTicks(0)
                .staleCheckTicks(0)
                .build();
    }

    public static final class MutableConfig {
        @ConfigEntry public boolean enabled = true;
        @ConfigEntry public Display display = new Display();
    }

    public static final class Display {
        @ConfigEntry @Range(min = 0.5, max = 4) public double scale = 1.0;
    }

    public record RecordConfig(@ConfigEntry int value, @ConfigEntry DisplayRecord display) {
    }

    public record DisplayRecord(@ConfigEntry @Range(min = 0.5, max = 4) double scale) {
    }

    public record NullableRecordConfig(@ConfigEntry NullableDisplayRecord display) {
    }

    public record NullableDisplayRecord(
            @ConfigEntry @Range(min = 0.5, max = 4) double scale,
            @ConfigEntry String mode) {
    }
}
