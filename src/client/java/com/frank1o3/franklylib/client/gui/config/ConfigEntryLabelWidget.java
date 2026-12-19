package com.frank1o3.franklylib.client.gui.config;

import com.frank1o3.franklylib.client.gui.FranklyDepthAware;
import com.frank1o3.franklylib.client.gui.FranklyTooltipSource;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

@Environment(EnvType.CLIENT)
public final class ConfigEntryLabelWidget extends AbstractWidget implements FranklyDepthAware, FranklyTooltipSource {

    private final Component text;
    private final @Nullable Component tooltip;

    public ConfigEntryLabelWidget(int x, int y, int width, int height, Component text, @Nullable Component tooltip) {
        super(x, y, width, height, text);
        this.text = text;
        this.tooltip = tooltip;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        int textY = getY() + (height - Minecraft.getInstance().font.lineHeight) / 2;
        graphics.text(Minecraft.getInstance().font, text, getX(), textY, 0xFFFFFFFF, false);
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return text.copy();
    }

    @Override
    public void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, text);
    }

    @Override
    public int getZIndex() {
        return 0;
    }

    @Override
    public void setZIndex(int zIndex) {
    }

    @Override
    public @Nullable Component getFranklyTooltip() {
        return tooltip;
    }

    @Override
    public boolean isFranklyTooltipHovered(double mouseX, double mouseY) {
        return active && visible && isMouseOver(mouseX, mouseY);
    }
}
