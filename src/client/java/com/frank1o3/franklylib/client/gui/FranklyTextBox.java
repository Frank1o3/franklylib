package com.frank1o3.franklylib.client.gui;

import com.frank1o3.franklylib.client.gui.style.FranklyUiStyle;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyles;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

@Environment(EnvType.CLIENT)
public class FranklyTextBox extends AbstractWidget implements FranklyDepthAware {
    private static final int COLOR_BG = 0x54_444444;
    private static final int COLOR_BORDER = 0xFF_BBBBBB;
    private static final int COLOR_TEXT = 0xFF_FFFFFF;

    private final Component text;
    private final @Nullable Identifier style;
    private final @Nullable String variant;
    private int zIndex;

    private FranklyTextBox(int x, int y, int width, int height, Component text,
            @Nullable Identifier style, @Nullable String variant, int zIndex) {
        super(x, y, width, height, text);
        this.text = text == null ? Component.empty() : text;
        this.style = style;
        this.variant = variant;
        this.zIndex = zIndex;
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
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        boolean hovered = FranklyInputPriority.isHovered(this, isHovered());
        FranklyUiStyles.ComponentState state = FranklyUiStyles.ComponentState.interactionState(
                active, hovered, isFocused());
        FranklyUiStyle uiStyle = FranklyUiStyles.resolveComponent(style, "text_box", variant, state,
                new FranklyUiStyle(COLOR_BG, COLOR_BG, COLOR_BG, COLOR_BORDER, COLOR_TEXT, COLOR_TEXT, COLOR_TEXT, 3,
                        FranklyUiStyle.BorderType.SQUARE, 0, 1));
        uiStyle.drawBox(graphics, getX(), getY(), width, height, hovered, active);

        Font font = Minecraft.getInstance().font;
        FranklyGuiUtils.drawFittedText(FranklyGuiUtils.Justify.LEFT, graphics, font, text,
                getX() + uiStyle.padding(), getY(), getX() + width - uiStyle.padding(),
                getY() + height, uiStyle.text(active));
    }

    @Override
    public void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, text);
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return text.copy();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private int x;
        private int y;
        private int width = 120;
        private int height = 20;
        private Component text = Component.empty();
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

        public Builder text(Component text) {
            this.text = text == null ? Component.empty() : text;
            return this;
        }

        public Builder message(Component text) {
            return text(text);
        }

        public Builder style(@Nullable Identifier style) {
            this.style = style;
            return this;
        }

        public Builder variant(@Nullable String variant) {
            if (variant != null && variant.isBlank()) {
                throw new IllegalArgumentException("Text box style variant cannot be blank");
            }
            this.variant = variant;
            return this;
        }

        public Builder zIndex(int zIndex) {
            this.zIndex = zIndex;
            return this;
        }

        public FranklyTextBox build() {
            int resolvedZIndex = zIndex != null
                    ? zIndex
                    : FranklyUiStyles.resolveComponent(style, "text_box", variant,
                            FranklyUiStyles.ComponentState.IDLE, FranklyUiStyle.DEFAULT).zIndex();
            return new FranklyTextBox(x, y, width, height, text, style, variant, resolvedZIndex);
        }
    }
}
