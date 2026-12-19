package com.frank1o3.franklylib.client.gui;

import com.frank1o3.franklylib.client.gui.style.FranklyUiStyle;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyles;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Predicate;

@Environment(EnvType.CLIENT)
public class FranklyInputBox extends EditBox implements FranklyDepthAware {
    private static final int COLOR_BG = 0x54_444444;
    private static final int COLOR_BORDER = 0xFF_BBBBBB;
    private static final int COLOR_TEXT = 0xFF_FFFFFF;
    private static final int COLOR_CURSOR = 0xFF_EEEEEE;

    private final @Nullable Identifier style;
    private final @Nullable Predicate<String> filter;
    private final @Nullable Consumer<String> onSubmit;
    private final @Nullable String variant;
    private int scrollOffset;
    private int zIndex;

    private FranklyInputBox(int x, int y, int width, int height, String initialValue,
            @Nullable Predicate<String> filter, int maxLength, @Nullable Consumer<String> onChanged,
            @Nullable Consumer<String> onSubmit, @Nullable Identifier style, @Nullable String variant, int zIndex) {
        super(Minecraft.getInstance().font, x, y, width, height, Component.empty());
        this.style = style;
        this.filter = filter;
        this.onSubmit = onSubmit;
        this.variant = variant;
        this.zIndex = zIndex;
        setBordered(false);
        setMaxLength(maxLength > 0 ? maxLength : Integer.MAX_VALUE);
        setTextColor(COLOR_TEXT);
        setValue(initialValue == null ? "" : initialValue);
        setResponder(value -> {
            if (onChanged != null) {
                onChanged.accept(value);
            }
        });
    }

    @Override
    public void setValue(String value) {
        if (value == null) {
            value = "";
        }
        if (filter == null || filter.test(value)) {
            super.setValue(value);
            setCursorPosition(getValue().length());
            scrollOffset = Math.min(scrollOffset, getValue().length());
        }
    }

    @Override
    public void insertText(String text) {
        String before = getValue();
        int cursorBefore = getCursorPosition();
        super.insertText(text);
        if (filter != null && !filter.test(getValue())) {
            super.setValue(before);
            setCursorPosition(Math.min(cursorBefore, before.length()));
        }
        updateScroll();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (isFocused() && active
                && (event.key() == 257 || event.key() == 335)
                && onSubmit != null) {
            onSubmit.accept(getValue());
            return true;
        }
        boolean handled = super.keyPressed(event);
        updateScroll();
        return handled;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!isFocused() || !active) {
            return false;
        }
        String before = getValue();
        boolean handled = super.charTyped(event);
        if (handled && filter != null && !filter.test(getValue())) {
            super.setValue(before);
            return false;
        }
        updateScroll();
        return handled;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        if (!event.isLeftMouse()) {
            return;
        }
        setFocused(true);
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        int padding = resolvedStyle().padding();
        int clickX = (int) event.x() - (getX() + padding);
        String visible = getVisibleValue(font);
        int relativeCursor = 0;
        for (int i = 0; i <= visible.length(); i++) {
            if (font.width(visible.substring(0, i)) > clickX) {
                relativeCursor = Math.max(0, i - 1);
                break;
            }
            relativeCursor = i;
        }
        setCursorPosition(Math.min(getValue().length(), scrollOffset + relativeCursor));
        updateScroll();
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        onClick(event, false);
    }

    @Override
    public int getZIndex() {
        return zIndex;
    }

    @Override
    public void setZIndex(int zIndex) {
        this.zIndex = zIndex;
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        boolean hoveredOrFocused = FranklyInputPriority.isHoveredOrFocused(this, isHovered(), isFocused());
        FranklyUiStyle uiStyle = resolvedStyle();
        uiStyle.drawBox(graphics, getX(), getY(), width, height, hoveredOrFocused, active);

        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        int textX = getX() + uiStyle.padding();
        int textY = getY() + (height - font.lineHeight) / 2;
        String visible = getVisibleValue(font);
        graphics.text(font, visible, textX, textY, uiStyle.text(active), false);

        int cursor = getCursorPosition();
        if (isFocused() && active && cursor >= scrollOffset
                && (int) (System.currentTimeMillis() / 500) % 2 == 0) {
            int relativeCursor = cursor - scrollOffset;
            if (relativeCursor >= 0 && relativeCursor <= visible.length()) {
                int caretX = textX + font.width(visible.substring(0, relativeCursor));
                graphics.fill(caretX, textY, caretX + 1, textY + font.lineHeight, uiStyle.accentColor());
            }
        }
    }

    private FranklyUiStyle resolvedStyle() {
        boolean hovered = FranklyInputPriority.isHovered(this, isHovered());
        FranklyUiStyles.ComponentState state = FranklyUiStyles.ComponentState.interactionState(
                active, hovered, isFocused());
        return FranklyUiStyles.resolveComponent(style, "input", variant, state,
                new FranklyUiStyle(COLOR_BG, COLOR_BG, COLOR_BG, COLOR_BORDER, COLOR_TEXT, COLOR_TEXT, COLOR_CURSOR, 3,
                        FranklyUiStyle.BorderType.SQUARE, 0, 1));
    }

    private String getVisibleValue(net.minecraft.client.gui.Font font) {
        updateScroll(font);
        scrollOffset = Math.max(0, Math.min(scrollOffset, getValue().length()));
        return getValue().substring(scrollOffset);
    }

    private void updateScroll() {
        updateScroll(Minecraft.getInstance().font);
    }

    private void updateScroll(net.minecraft.client.gui.Font font) {
        int cursor = getCursorPosition();
        if (cursor < scrollOffset) {
            scrollOffset = cursor;
        }
        int availableWidth = width - resolvedStyle().padding() * 2;
        while (scrollOffset < getValue().length()
                && scrollOffset < cursor
                && font.width(getValue().substring(scrollOffset)) > availableWidth) {
            scrollOffset++;
        }
        if (font.width(getValue().substring(scrollOffset)) <= availableWidth) {
            return;
        }
        scrollOffset = Math.min(cursor, getValue().length());
        while (scrollOffset > 0
                && font.width(getValue().substring(scrollOffset)) <= availableWidth) {
            scrollOffset--;
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private int x;
        private int y;
        private int width = 120;
        private int height = 20;
        private String initialValue = "";
        private @Nullable Predicate<String> filter;
        private int maxLength = -1;
        private @Nullable Consumer<String> onChanged;
        private @Nullable Consumer<String> onSubmit;
        private @Nullable Identifier style;
        private @Nullable String variant;
        private @Nullable Integer zIndex;

        public Builder bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder initialValue(String initialValue) {
            this.initialValue = initialValue;
            return this;
        }

        public Builder filter(Predicate<String> filter) {
            this.filter = filter;
            return this;
        }

        public Builder maxLength(int maxLength) {
            this.maxLength = maxLength;
            return this;
        }

        public Builder onChanged(Consumer<String> onChanged) {
            this.onChanged = onChanged;
            return this;
        }

        public Builder onSubmit(Consumer<String> onSubmit) {
            this.onSubmit = onSubmit;
            return this;
        }

        public Builder style(@Nullable Identifier style) {
            this.style = style;
            return this;
        }

        public Builder variant(@Nullable String variant) {
            if (variant != null && variant.isBlank()) {
                throw new IllegalArgumentException("Input style variant cannot be blank");
            }
            this.variant = variant;
            return this;
        }

        public Builder zIndex(int zIndex) {
            this.zIndex = zIndex;
            return this;
        }

        public FranklyInputBox build() {
            int resolvedZIndex = zIndex != null
                    ? zIndex
                    : FranklyUiStyles.resolveComponent(style, "input", variant,
                            FranklyUiStyles.ComponentState.IDLE, FranklyUiStyle.DEFAULT).zIndex();
            return new FranklyInputBox(x, y, width, height, initialValue, filter, maxLength,
                    onChanged, onSubmit, style, variant, resolvedZIndex);
        }
    }
}
