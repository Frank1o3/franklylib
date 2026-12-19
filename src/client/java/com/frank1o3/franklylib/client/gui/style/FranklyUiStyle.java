package com.frank1o3.franklylib.client.gui.style;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The resolved visual properties for a UI element. Values are ARGB colours.
 * This deliberately stays small: it is a shared skin, not a second layout
 * language.
 */
@Environment(EnvType.CLIENT)
public record FranklyUiStyle(int background, int hoverBackground, int disabledBackground,
        int borderColor, int textColor, int disabledTextColor, int accentColor, int selectedBackground,
        int padding, BorderType borderType, int borderRadius, int borderWidth,
        int zIndex) {

    public FranklyUiStyle(int background, int hoverBackground, int disabledBackground,
            int borderColor, int textColor, int disabledTextColor, int accentColor,
            int padding, BorderType borderType, int borderRadius, int borderWidth, int zIndex) {
        this(background, hoverBackground, disabledBackground, borderColor, textColor, disabledTextColor, accentColor,
                selectedBackground(accentColor), padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle(int background, int hoverBackground, int disabledBackground,
            int borderColor, int textColor, int disabledTextColor, int accentColor,
            int padding, BorderType borderType, int borderRadius, int borderWidth) {
        this(background, hoverBackground, disabledBackground, borderColor, textColor, disabledTextColor, accentColor,
                selectedBackground(accentColor), padding, borderType, borderRadius, borderWidth, 0);
    }

    public static final FranklyUiStyle DEFAULT = new FranklyUiStyle(
            0x54444444, 0x54666666, 0x54222222, 0xFFBBBBBB,
            0xFFFFFFFF, 0xFF666666, 0xFF66CC66, selectedBackground(0xFF66CC66),
            2, BorderType.SQUARE, 0, 1, 0);

    public enum BorderType { NONE, SQUARE, ROUNDED }

    public int background(boolean hovered, boolean active) {
        return active ? (hovered ? hoverBackground : background) : disabledBackground;
    }

    public int text(boolean active) {
        return active ? textColor : disabledTextColor;
    }

    /** Returns this style with every colour's alpha multiplied by {@code alpha}. */
    public FranklyUiStyle withAlpha(float alpha) {
        return new FranklyUiStyle(applyAlpha(background, alpha), applyAlpha(hoverBackground, alpha),
                applyAlpha(disabledBackground, alpha), applyAlpha(borderColor, alpha), applyAlpha(textColor, alpha),
                applyAlpha(disabledTextColor, alpha), applyAlpha(accentColor, alpha),
                applyAlpha(selectedBackground, alpha), padding, borderType,
                borderRadius, borderWidth, zIndex);
    }

    /** Returns a copy of this style with the given z-index. */
    public FranklyUiStyle withZIndex(int zIndex) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth,
                zIndex);
    }

    /** CSS-style state overrides for building themed variants without constructing a full record. */
    public FranklyUiStyle withBackground(int background) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withHoverBackground(int hoverBackground) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withDisabledBackground(int disabledBackground) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withBorder(int borderColor, BorderType borderType, int borderRadius, int borderWidth) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType,
                Math.max(0, borderRadius), Math.max(0, borderWidth), zIndex);
    }

    public FranklyUiStyle withTextColors(int textColor, int disabledTextColor) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withAccent(int accentColor) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground(accentColor), padding, borderType,
                borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withSelectedBackground(int selectedBackground) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, padding, borderType, borderRadius, borderWidth, zIndex);
    }

    public FranklyUiStyle withPadding(int padding) {
        return new FranklyUiStyle(background, hoverBackground, disabledBackground, borderColor, textColor,
                disabledTextColor, accentColor, selectedBackground, Math.max(0, padding), borderType,
                borderRadius, borderWidth, zIndex);
    }

    /** Alias that matches common CSS/animation terminology. */
    public FranklyUiStyle withOpacity(float opacity) {
        return withAlpha(opacity);
    }

    /** Parses #RGB, #RGBA, #RRGGBB, legacy #AARRGGBB, rgb(), and rgba() colours. */
    public static int parseCssColor(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Colour cannot be null");
        }
        String css = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (css.startsWith("#")) {
            String hex = css.substring(1);
            if (hex.length() == 3) {
                StringBuilder expanded = new StringBuilder(8);
                for (int i = 0; i < hex.length(); i++) {
                    char c = hex.charAt(i);
                    expanded.append(c).append(c);
                }
                hex = expanded.toString();
            }
            if (hex.length() == 4) {
                StringBuilder expanded = new StringBuilder(8);
                for (int i = 0; i < hex.length(); i++) {
                    char c = hex.charAt(i);
                    expanded.append(c).append(c);
                }
                hex = expanded.toString();
                int rgb = (int) (Long.parseLong(hex.substring(0, 6), 16) & 0xFFFFFF);
                int alpha = (int) (Long.parseLong(hex.substring(6, 8), 16) & 0xFF);
                return (alpha << 24) | rgb;
            }
            if (hex.length() == 6) {
                return (int) (0xFF000000L | Long.parseLong(hex, 16));
            }
            if (hex.length() == 8) {
                return (int) Long.parseLong(hex, 16);
            }
            throw new IllegalArgumentException("Invalid CSS hex colour: " + value);
        }
        if (css.startsWith("rgb")) {
            boolean alpha = css.startsWith("rgba");
            int open = css.indexOf('(');
            int close = css.indexOf(')', open + 1);
            if (open < 0 || close < 0) {
                throw new IllegalArgumentException("Invalid CSS RGB colour: " + value);
            }
            String[] parts = css.substring(open + 1, close).split(",");
            if (parts.length != (alpha ? 4 : 3)) {
                throw new IllegalArgumentException("Invalid CSS RGB colour: " + value);
            }
            int red = clampCssChannel(parts[0]);
            int green = clampCssChannel(parts[1]);
            int blue = clampCssChannel(parts[2]);
            int a = alpha ? Math.round(cssFloat(parts[3]) * 255f) : 255;
            a = Math.clamp(a, 0, 255);
            return (a << 24) | (red << 16) | (green << 8) | blue;
        }
        return switch (css) {
            case "transparent" -> 0x00000000;
            case "black" -> 0xFF000000;
            case "white" -> 0xFFFFFFFF;
            case "red" -> 0xFFFF0000;
            case "green" -> 0xFF008000;
            case "blue" -> 0xFF0000FF;
            case "yellow" -> 0xFFFFFF00;
            case "gray", "grey" -> 0xFF808080;
            default -> throw new IllegalArgumentException("Unsupported CSS colour: " + value);
        };
    }

    private static int clampCssChannel(String value) {
        return Math.clamp(Math.round(cssFloat(value)), 0, 255);
    }

    private static float cssFloat(String value) {
        String trimmed = value.trim();
        if (trimmed.endsWith("%")) {
            return Float.parseFloat(trimmed.substring(0, trimmed.length() - 1)) * 2.55f;
        }
        return Float.parseFloat(trimmed);
    }

    /** Draws a fill and optional border using only vanilla GUI primitives. */
    public void drawBox(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            boolean hovered, boolean active) {
        drawRoundedRect(graphics, x, y, width, height, background(hovered, active),
                borderType == BorderType.ROUNDED ? borderRadius : 0);
        if (borderType != BorderType.NONE && borderWidth > 0) {
            drawBorder(graphics, x, y, width, height, borderColor,
                    borderType == BorderType.ROUNDED ? borderRadius : 0, borderWidth);
        }
    }

    public static void drawRoundedRect(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int color, int radius) {
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        if (r == 0) {
            graphics.fill(x, y, x + width, y + height, color);
            return;
        }
        // A scanline rasterisation gives consistent rounded corners without a texture.
        for (int row = 0; row < height; row++) {
            int inset = row < r ? cornerInset(r, row) : row >= height - r ? cornerInset(r, height - 1 - row) : 0;
            graphics.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
        }
    }

    private static void drawBorder(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            int color, int radius, int thickness) {
        int max = Math.min(thickness, Math.min(width, height) / 2);
        for (int inset = 0; inset < max; inset++) {
            int w = width - inset * 2;
            int h = height - inset * 2;
            int r = Math.max(0, radius - inset);
            for (int row = 0; row < h; row++) {
                int corner = row < r ? cornerInset(r, row) : row >= h - r ? cornerInset(r, h - 1 - row) : 0;
                if (row < max || row >= h - max) {
                    graphics.fill(x + inset + corner, y + inset + row, x + inset + w - corner, y + inset + row + 1, color);
                } else {
                    graphics.fill(x + inset + corner, y + inset + row, x + inset + max, y + inset + row + 1, color);
                    graphics.fill(x + inset + w - max, y + inset + row, x + inset + w - corner, y + inset + row + 1, color);
                }
            }
        }
    }

    private static int cornerInset(int radius, int row) {
        double dy = radius - row - .5d;
        return Math.max(0, radius - (int) Math.ceil(Math.sqrt(radius * radius - dy * dy)));
    }

    private static int applyAlpha(int color, float alpha) {
        int base = color >>> 24;
        return (Math.round(base * Math.clamp(alpha, 0f, 1f)) << 24) | (color & 0x00FFFFFF);
    }

    private static int selectedBackground(int accentColor) {
        return (0x88 << 24) | (accentColor & 0x00FFFFFF);
    }
}
