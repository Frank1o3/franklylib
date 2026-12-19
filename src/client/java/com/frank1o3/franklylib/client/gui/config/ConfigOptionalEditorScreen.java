package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.client.gui.BaseFranklyScreen;
import com.frank1o3.franklylib.client.gui.FranklyButton;
import com.frank1o3.franklylib.client.gui.FranklyInputBox;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.Consumer;

@Environment(EnvType.CLIENT)
final class ConfigOptionalEditorScreen extends BaseFranklyScreen {

    private final Class<?> valueType;
    private final Consumer<Object> onChanged;
    private boolean enabled;
    private String value = "";
    private String message = "";

    ConfigOptionalEditorScreen(Component title, @Nullable Screen parent, Optional<?> current, Class<?> valueType,
            Consumer<Object> onChanged) {
        super(title, parent, panelWidth(), panelHeight());
        this.valueType = valueType;
        this.onChanged = onChanged;
        this.enabled = current.isPresent();
        current.ifPresent(currentValue -> value = currentValue.toString());
    }

    @Override
    protected void init() {
        super.init();
        int contentX = panelX() + 12;
        int contentY = panelY() + 48;
        int contentWidth = panelWidth - 24;
        addRenderableWidget(FranklyButton.builder()
                .bounds(contentX, contentY, 78, 20)
                .message(Component.literal(enabled ? "Enabled" : "Empty"))
                .onPress(button -> {
                    enabled = !enabled;
                    message = "";
                    rebuild();
                })
                .build());
        if (enabled) {
            addRenderableWidget(FranklyInputBox.builder()
                    .bounds(contentX + 86, contentY, contentWidth - 86, 20)
                    .initialValue(value)
                    .onChanged(updated -> value = updated)
                    .build());
        }

        int buttonY = panelY() + panelHeight - 34;
        addRenderableWidget(FranklyButton.builder()
                .bounds(panelX() + panelWidth - 190, buttonY, 82, 20)
                .message(Component.literal("Done"))
                .onPress(button -> apply())
                .build());
        addRenderableWidget(FranklyButton.builder()
                .bounds(panelX() + panelWidth - 98, buttonY, 86, 20)
                .message(Component.literal("Cancel"))
                .onPress(button -> returnToParent())
                .build());
    }

    @Override
    protected void renderPanelContent(GuiGraphicsExtractor graphics, int panelX, int panelY,
            int mouseX, int mouseY, float delta) {
        if (!message.isBlank()) {
            graphics.text(Minecraft.getInstance().font, Component.literal(message),
                    panelX + 12, panelY + panelHeight - 52, 0xFFFF7777, false);
        }
    }

    private void apply() {
        if (!enabled) {
            onChanged.accept(Optional.empty());
            returnToParent();
            return;
        }
        try {
            onChanged.accept(Optional.of(ConfigWidgetValueParser.parse(valueType, value)));
            returnToParent();
        } catch (IllegalArgumentException exception) {
            message = exception.getMessage();
        }
    }

    private void returnToParent() {
        minecraft.gui.setScreen(parent);
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    private static int panelWidth() {
        int width = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        return Math.min(420, Math.max(280, width - 20));
    }

    private static int panelHeight() {
        int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        return Math.min(240, Math.max(160, height - 20));
    }
}
