package com.frank1o3.franklylib.client.config;

import com.frank1o3.franklylib.client.gui.BaseFranklyScreen;
import com.frank1o3.franklylib.client.gui.FranklyButton;
import com.frank1o3.franklylib.client.gui.FranklyScrollPanel;
import com.frank1o3.franklylib.client.gui.config.ConfigEntryLabelWidget;
import com.frank1o3.franklylib.client.gui.config.ConfigWidgetContext;
import com.frank1o3.franklylib.client.gui.config.ConfigWidgetProviderRegistry;
import com.frank1o3.franklylib.config.ConfigEditEntry;
import com.frank1o3.franklylib.config.ConfigEditSession;
import com.frank1o3.franklylib.config.ConfigFieldEntry;
import com.frank1o3.franklylib.config.ConfigValidationException;
import com.frank1o3.franklylib.config.ConfigValidationIssue;
import com.frank1o3.franklylib.config.ConfigValidationResult;
import com.frank1o3.franklylib.config.FranklyConfigHolder;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ConcurrentModificationException;

/**
 * Generated editor for scalar and custom-provider config entries. Edits stay
 * in a detached draft until the user applies them.
 */
@Environment(EnvType.CLIENT)
public final class ConfigEditorScreen<T> extends BaseFranklyScreen {

    private static final Logger LOGGER = LoggerFactory.getLogger("franklylib/config-ui");
    private static final int LABEL_WIDTH = 156;
    private static final int RESET_BUTTON_WIDTH = 42;
    private static final int ROW_HEIGHT = 24;
    private final ConfigEditSession<T> editSession;
    private String validationMessage = "";
    private @Nullable FranklyButton applyButton;

    public ConfigEditorScreen(Component title, @Nullable Screen parent, FranklyConfigHolder<T> holder) {
        super(title, parent, panelWidth(), panelHeight());
        this.editSession = holder.beginEdit();
    }

    @Override
    protected void init() {
        super.init();
        int contentX = panelX() + 12;
        int contentY = panelY() + 34;
        int contentWidth = panelWidth - 24;
        int contentHeight = panelHeight - 82;
        FranklyScrollPanel panel = FranklyScrollPanel.create(contentX, contentY, contentWidth, contentHeight);
        addRenderableWidget(panel);
        int labelWidth = Math.min(LABEL_WIDTH, Math.max(90, contentWidth - RESET_BUTTON_WIDTH - 8 - 80));
        int widgetWidth = contentWidth - labelWidth - RESET_BUTTON_WIDTH - 8;
        int resetX = contentX + contentWidth - RESET_BUTTON_WIDTH;

        List<ConfigEditEntry> entries = new ArrayList<>(editSession.entries());
        entries.sort(Comparator
                .comparing((ConfigEditEntry field) -> category(field.entry()))
                .thenComparingInt(field -> field.entry().order())
                .thenComparing(ConfigEditEntry::pathString));

        int offsetY = 4;
        String currentCategory = null;
        for (ConfigEditEntry field : entries) {
            ConfigFieldEntry entry = field.entry();
            String nextCategory = category(entry);
            if (!nextCategory.equals(currentCategory)) {
                currentCategory = nextCategory;
                ConfigEntryLabelWidget categoryLabel = new ConfigEntryLabelWidget(
                        contentX, contentY + offsetY, contentWidth - RESET_BUTTON_WIDTH - 8, 20,
                        Component.literal(currentCategory), null);
                panel.addChild(categoryLabel, 0, offsetY);
                String categoryToReset = currentCategory;
                panel.addChild(FranklyButton.builder()
                        .bounds(resetX, contentY + offsetY, RESET_BUTTON_WIDTH, 20)
                        .message(Component.literal("Reset"))
                        .active(entries.stream().anyMatch(candidate -> !candidate.entry().readOnly()
                                && category(candidate.entry()).equals(categoryToReset)))
                        .onPress(button -> resetCategory(categoryToReset, entries))
                        .build(), resetX - contentX, offsetY);
                offsetY += 24;
            }

            Object value = editSession.value(field.path());
            ConfigWidgetContext context = new ConfigWidgetContext(entry,
                    contentX + labelWidth, contentY + offsetY,
                    widgetWidth, 20,
                    value,
                    changed -> updateDraft(field, changed),
                    message -> validationMessage = message,
                    this,
                    () -> editSession.value(field.path()));
            AbstractWidget widget;
            if (!entry.readOnly() && ConfigWidgetProviderRegistry.providerFor(entry) == null) {
                LOGGER.warn("No config widget provider registered for entry {} of type {}",
                        field.pathString(), entry.type().getTypeName());
                widget = new ConfigEntryLabelWidget(contentX + labelWidth, contentY + offsetY,
                        widgetWidth, 20,
                        Component.literal("No editor for " + entry.type().getSimpleName()), null);
            } else {
                widget = ConfigWidgetProviderRegistry.createWidget(context);
            }
            if (entry.readOnly()) {
                panel.addChild(widget, 0, offsetY);
            } else {
                Component labelText = context.label();
                if (entry.restartRequired()) {
                    labelText = labelText.copy().append(Component.literal(" *"));
                }
                if (!entry.unit().isBlank()) {
                    labelText = labelText.copy().append(Component.literal(" (" + entry.unit() + ")"));
                }
                panel.addChild(new ConfigEntryLabelWidget(contentX, contentY + offsetY,
                        labelWidth - 8, 20, labelText, tooltip(entry)), 0, offsetY);
                panel.addChild(widget, labelWidth, offsetY);
                panel.addChild(FranklyButton.builder()
                        .bounds(resetX, contentY + offsetY, RESET_BUTTON_WIDTH, 20)
                        .message(Component.literal("Reset"))
                        .onPress(button -> resetEntry(field))
                        .build(), resetX - contentX, offsetY);
            }
            offsetY += ROW_HEIGHT;
        }

        int buttonY = panelY() + panelHeight - 34;
        applyButton = FranklyButton.builder()
                .bounds(panelX() + panelWidth - 190, buttonY, 82, 20)
                .message(Component.literal("Apply"))
                .active(editSession.isDirty())
                .onPress(button -> applyDraft())
                .build();
        addRenderableWidget(applyButton);
        addRenderableWidget(FranklyButton.builder()
                .bounds(panelX() + panelWidth - 98, buttonY, 86, 20)
                .message(Component.literal("Discard"))
                .onPress(button -> discardDraft())
                .build());
    }

    @Override
    protected void renderPanelContent(GuiGraphicsExtractor graphics, int panelX, int panelY,
            int mouseX, int mouseY, float delta) {
        if (applyButton != null) {
            applyButton.active = editSession.isDirty();
        }
        if (!validationMessage.isBlank()) {
            graphics.text(Minecraft.getInstance().font, Component.literal(validationMessage),
                    panelX + 12, panelY + panelHeight - 52, 0xFFFF7777, false);
        } else {
            Component status = Component.literal(editSession.isDirty() ? "Unsaved changes" : "No changes");
            int color = editSession.isDirty() ? 0xFFFFDD88 : 0xFFBBBBBB;
            graphics.text(Minecraft.getInstance().font, status, panelX + 12,
                    panelY + panelHeight - 52, color, false);
        }
    }

    @Override
    public void onClose() {
        if (!editSession.isClosed()) {
            editSession.discard();
        }
        super.onClose();
    }

    private void updateDraft(ConfigEditEntry field, Object value) {
        try {
            editSession.set(field.path(), value);
            validationMessage = "";
            if (applyButton != null) {
                applyButton.active = editSession.isDirty();
            }
        } catch (IllegalArgumentException | com.frank1o3.franklylib.config.ConfigValueException exception) {
            validationMessage = exception.getMessage();
            LOGGER.warn("Could not update config draft entry {}: {}", field.pathString(), exception.getMessage());
        }
    }

    private void applyDraft() {
        ConfigValidationResult<T> validation = editSession.validate();
        if (!validation.isValid()) {
            ConfigValidationIssue issue = validation.issues().stream()
                    .filter(candidate -> candidate.action() == ConfigValidationIssue.Action.REJECTED
                            || candidate.action() == ConfigValidationIssue.Action.RESTORED_PREVIOUS)
                    .findFirst()
                    .orElse(validation.issues().getFirst());
            validationMessage = issue.field() + ": " + issue.message();
            return;
        }
        try {
            editSession.apply();
            minecraft.gui.setScreen(parent);
        } catch (ConfigValidationException exception) {
            validationMessage = firstIssue(exception.result());
        } catch (ConcurrentModificationException exception) {
            validationMessage = exception.getMessage();
        }
    }

    private void discardDraft() {
        editSession.discard();
        minecraft.gui.setScreen(parent);
    }

    private void resetEntry(ConfigEditEntry field) {
        resetEntries(List.of(field));
    }

    private void resetCategory(String category, List<ConfigEditEntry> entries) {
        List<ConfigEditEntry> categoryEntries = entries.stream()
                .filter(field -> !field.entry().readOnly() && category(field.entry()).equals(category))
                .toList();
        resetEntries(categoryEntries);
    }

    private void resetEntries(List<ConfigEditEntry> fields) {
        try {
            for (ConfigEditEntry field : fields) {
                editSession.reset(field.path());
            }
            validationMessage = "";
            clearWidgets();
            init();
        } catch (IllegalArgumentException | com.frank1o3.franklylib.config.ConfigValueException exception) {
            validationMessage = exception.getMessage();
            LOGGER.warn("Could not reset config draft entries: {}", exception.getMessage());
        }
    }

    private static String category(ConfigFieldEntry entry) {
        String category = entry.category().isBlank() ? "General" : entry.category();
        return entry.subcategory().isBlank() ? category : category + " / " + entry.subcategory();
    }

    private static @Nullable Component tooltip(ConfigFieldEntry entry) {
        Component result;
        if (!entry.tooltip().isBlank()) {
            result = Component.translatable(entry.tooltip());
        } else if (!entry.description().isBlank()) {
            result = Component.translatable(entry.description());
        } else if (!entry.comment().isBlank()) {
            result = Component.literal(entry.comment());
        } else {
            result = null;
        }
        if (!entry.restartRequired()) {
            return result;
        }
        Component restart = Component.literal("Restart required");
        return result == null ? restart : result.copy().append(Component.literal("\n")).append(restart);
    }

    private static String firstIssue(ConfigValidationResult<?> result) {
        return result.issues().stream().findFirst()
                .map(issue -> issue.field() + ": " + issue.message())
                .orElse("The config could not be applied");
    }

    private static int panelWidth() {
        int width = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        return Math.min(460, Math.max(280, width - 20));
    }

    private static int panelHeight() {
        int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        return Math.min(340, Math.max(180, height - 20));
    }
}
