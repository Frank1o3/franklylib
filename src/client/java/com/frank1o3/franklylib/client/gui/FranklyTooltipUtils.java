package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import com.frank1o3.franklylib.FranklyLib;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyle;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyles;
import org.jetbrains.annotations.Nullable;

@Environment(EnvType.CLIENT)
public final class FranklyTooltipUtils {
    private static final int BG = 0xCC_222233;
    private static final int BORDER = 0xFF_9999AA;
    private static final int TEXT = 0xFF_FFFFFF;

    private FranklyTooltipUtils() {
    }

    public static void drawTooltip(GuiGraphicsExtractor graphics, Font font, int x, int y, Component message) {
        drawTooltip(graphics, font, x, y, message, null);
    }

    /** Draws a tooltip using the optional resource-pack style. */
    public static void drawTooltip(GuiGraphicsExtractor graphics, Font font, int x, int y, Component message,
            @Nullable Identifier style) {
        drawTooltip(graphics, font, x, y, message, style, null);
    }

    /** Draws a tooltip using an optional resource-pack style and tooltip component variant. */
    public static void drawTooltip(GuiGraphicsExtractor graphics, Font font, int x, int y, Component message,
            @Nullable Identifier style, @Nullable String variant) {
        if (message == null || message.getString().isBlank()) {
            return;
        }
        if (variant != null && variant.isBlank()) {
            throw new IllegalArgumentException("Tooltip style variant cannot be blank");
        }
        int screenWidth = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        int screenHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        int textMaxWidth = Math.max(1, Math.min(220, screenWidth - 12));
        var lines = font.split(message, textMaxWidth);
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        FranklyUiStyle uiStyle = FranklyUiStyles.resolveComponent(
                style == null ? FranklyLib.id("tooltip") : style, "tooltip", variant,
                FranklyUiStyles.ComponentState.IDLE,
                new FranklyUiStyle(BG, BG, BG, BORDER, TEXT, TEXT, TEXT, 4, FranklyUiStyle.BorderType.SQUARE, 0, 1));
        int width = textWidth + uiStyle.padding() * 2;
        int height = Math.max(1, lines.size()) * font.lineHeight + 6;
        x = Math.clamp(x, 2, Math.max(2, screenWidth - width - 2));
        y = y + height > screenHeight - 2 ? Math.max(2, y - height - 16) : Math.max(2, y);
        uiStyle.drawBox(graphics, x, y, width, height, false, true);
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, lines.get(i), x + uiStyle.padding(), y + 3 + i * font.lineHeight,
                    uiStyle.textColor(), false);
        }
    }
}
