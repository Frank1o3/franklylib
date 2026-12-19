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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Environment(EnvType.CLIENT)
final class ConfigStringMapScreen extends BaseFranklyScreen {

    private static final int REMOVE_WIDTH = 52;
    private final Class<?> valueType;
    private final Consumer<Object> onChanged;
    private final List<MapEntryDraft> draft = new ArrayList<>();
    private String newKey = "";
    private String newValue = "";
    private String message = "";

    ConfigStringMapScreen(Component title, @Nullable Screen parent, Map<?, ?> values, Class<?> valueType,
            Consumer<Object> onChanged) {
        super(title, parent, panelWidth(), panelHeight());
        this.valueType = valueType;
        this.onChanged = onChanged;
        values.forEach((key, value) -> draft.add(new MapEntryDraft(
                key == null ? "" : key.toString(),
                key == null,
                value == null ? "" : value.toString(),
                value == null)));
    }

    @Override
    protected void init() {
        super.init();
        int contentX = panelX() + 12;
        int contentY = panelY() + 34;
        int contentWidth = panelWidth - 24;
        int contentHeight = panelHeight - 124;
        int columnWidth = (contentWidth - REMOVE_WIDTH - 8) / 2;
        FranklyScrollPanel panel = FranklyScrollPanel.create(contentX, contentY, contentWidth, contentHeight);
        addRenderableWidget(panel);

        for (int index = 0; index < draft.size(); index++) {
            int itemIndex = index;
            MapEntryDraft item = draft.get(index);
            int offsetY = 4 + index * 24;
            panel.addChild(FranklyInputBox.builder()
                    .bounds(contentX, contentY + offsetY, columnWidth, 20)
                    .initialValue(item.key)
                    .onChanged(value -> {
                        item.key = value;
                        item.isNullKey = false;
                    })
                    .build(), 0, offsetY);
            panel.addChild(FranklyInputBox.builder()
                    .bounds(contentX + columnWidth + 8, contentY + offsetY, columnWidth, 20)
                    .initialValue(item.value)
                    .onChanged(value -> {
                        item.value = value;
                        item.isNullValue = false;
                    })
                    .build(), columnWidth + 8, offsetY);
            panel.addChild(FranklyButton.builder()
                    .bounds(contentX + contentWidth - REMOVE_WIDTH, contentY + offsetY, REMOVE_WIDTH, 20)
                    .message(Component.literal("Remove"))
                    .onPress(button -> {
                        draft.remove(itemIndex);
                        rebuild();
                    })
                    .build(), contentWidth - REMOVE_WIDTH, offsetY);
        }

        int addY = contentY + contentHeight + 8;
        addRenderableWidget(FranklyInputBox.builder()
                .bounds(contentX, addY, columnWidth, 20)
                .initialValue(newKey)
                .onChanged(value -> newKey = value)
                .build());
        addRenderableWidget(FranklyInputBox.builder()
                .bounds(contentX + columnWidth + 8, addY, columnWidth, 20)
                .initialValue(newValue)
                .onChanged(value -> newValue = value)
                .build());
        addRenderableWidget(FranklyButton.builder()
                .bounds(contentX + contentWidth - REMOVE_WIDTH, addY, REMOVE_WIDTH, 20)
                .message(Component.literal("Add"))
                .onPress(button -> addEntry())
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

    private void addEntry() {
        if (draft.stream().anyMatch(entry -> !entry.isNullKey && entry.key.equals(newKey))) {
            message = "That key is already in the map";
            return;
        }
        draft.add(new MapEntryDraft(newKey, false, newValue, false));
        newKey = "";
        newValue = "";
        message = "";
        rebuild();
    }

    private void apply() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (MapEntryDraft item : draft) {
            if (item.isNullKey) {
                message = "Map keys cannot be null";
                return;
            }
            if (result.containsKey(item.key)) {
                message = "Map keys must be unique";
                return;
            }
            Object value;
            try {
                value = item.isNullValue ? null : ConfigWidgetValueParser.parse(valueType, item.value);
            } catch (IllegalArgumentException exception) {
                message = "Value for '" + item.key + "': " + exception.getMessage();
                return;
            }
            result.put(item.key, value);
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

    private static final class MapEntryDraft {
        private String key;
        private boolean isNullKey;
        private String value;
        private boolean isNullValue;

        private MapEntryDraft(String key, boolean isNullKey, String value, boolean isNullValue) {
            this.key = key;
            this.isNullKey = isNullKey;
            this.value = value;
            this.isNullValue = isNullValue;
        }
    }
}
