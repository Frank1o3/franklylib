package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.client.gui.BaseFranklyScreen;
import com.frank1o3.franklylib.client.gui.FranklyButton;
import com.frank1o3.franklylib.client.gui.FranklyInputBox;
import com.frank1o3.franklylib.client.gui.FranklyScrollPanel;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

@Environment(EnvType.CLIENT)
final class ConfigCollectionEditorScreen extends BaseFranklyScreen {

    private final Class<?> elementType;
    private final boolean set;
    private final Consumer<Object> onChanged;
    private final List<ItemDraft> draft = new ArrayList<>();
    private String newValue = "";
    private String message = "";

    ConfigCollectionEditorScreen(Component title, @Nullable Screen parent, Collection<?> values,
            Class<?> elementType, boolean set, Consumer<Object> onChanged) {
        super(title, parent, panelWidth(), panelHeight());
        this.elementType = elementType;
        this.set = set;
        this.onChanged = onChanged;
        values.forEach(value -> draft.add(new ItemDraft(value == null ? "" : value.toString(), value == null)));
    }

    @Override
    protected void init() {
        super.init();
        int contentX = panelX() + 12;
        int contentY = panelY() + 34;
        int contentWidth = panelWidth - 24;
        int contentHeight = panelHeight - 124;
        FranklyScrollPanel panel = FranklyScrollPanel.create(contentX, contentY, contentWidth, contentHeight);
        addRenderableWidget(panel);

        for (int index = 0; index < draft.size(); index++) {
            int itemIndex = index;
            ItemDraft item = draft.get(index);
            int offsetY = 4 + index * 24;
            panel.addChild(FranklyInputBox.builder()
                    .bounds(contentX, contentY + offsetY, contentWidth - 58, 20)
                    .initialValue(item.text)
                    .onChanged(value -> {
                        item.text = value;
                        item.isNull = false;
                    })
                    .build(), 0, offsetY);
            panel.addChild(FranklyButton.builder()
                    .bounds(contentX + contentWidth - 52, contentY + offsetY, 52, 20)
                    .message(Component.literal("Remove"))
                    .onPress(button -> {
                        draft.remove(itemIndex);
                        rebuild();
                    })
                    .build(), contentWidth - 52, offsetY);
        }

        int addY = contentY + contentHeight + 8;
        addRenderableWidget(FranklyInputBox.builder()
                .bounds(contentX, addY, contentWidth - 58, 20)
                .initialValue(newValue)
                .onChanged(value -> newValue = value)
                .build());
        addRenderableWidget(FranklyButton.builder()
                .bounds(contentX + contentWidth - 52, addY, 52, 20)
                .message(Component.literal("Add"))
                .onPress(button -> addValue())
                .build());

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

    private void addValue() {
        draft.add(new ItemDraft(newValue, false));
        newValue = "";
        message = "";
        rebuild();
    }

    private void apply() {
        Collection<Object> result = set ? new LinkedHashSet<>() : new ArrayList<>();
        for (int index = 0; index < draft.size(); index++) {
            ItemDraft item = draft.get(index);
            Object value;
            try {
                value = item.isNull ? null : ConfigWidgetValueParser.parse(elementType, item.text);
            } catch (IllegalArgumentException exception) {
                message = "Item " + (index + 1) + ": " + exception.getMessage();
                return;
            }
            if (!result.add(value) && set) {
                message = "Set values must be unique";
                return;
            }
        }
        onChanged.accept(result);
        returnToParent();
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
        return Math.min(320, Math.max(200, height - 20));
    }

    private static final class ItemDraft {
        private String text;
        private boolean isNull;

        private ItemDraft(String text, boolean isNull) {
            this.text = text;
            this.isNull = isNull;
        }
    }
}
