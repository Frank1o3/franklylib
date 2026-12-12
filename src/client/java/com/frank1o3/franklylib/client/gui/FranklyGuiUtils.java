package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Shared drawing helpers for Proportionality's client-side screens.
 *
 * <p>
 * Pulled out of {@link ScaleSlider} and the screen classes so the same
 * scrolling-text and entity-preview logic isn't duplicated between
 * {@code ScaleScreen} and the admin panel.
 */
@Environment(EnvType.CLIENT)
public final class FranklyGuiUtils {

    private static final float ENTITY_PREVIEW_Y_OFFSET = 0.0625F;

    private FranklyGuiUtils() {
        throw new UnsupportedOperationException("Utility class");
    }

    /** Returns the current mouse X coordinate in GUI-scaled screen pixels. */
    public static int mouseX() {
        Minecraft minecraft = Minecraft.getInstance();
        return (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
    }

    /** Returns the current mouse Y coordinate in GUI-scaled screen pixels. */
    public static int mouseY() {
        Minecraft minecraft = Minecraft.getInstance();
        return (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
    }

    /** Returns the current game-time partial tick for drawing interpolated UI content. */
    public static float partialTick() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    public enum Justify {
        LEFT, CENTER
    }

    // -------------------------------------------------------------------------
    // Text
    // -------------------------------------------------------------------------

    /**
     * Draws {@code text} between {@code left} and {@code right}, horizontally
     * scrolling it if it's wider than the available space, otherwise justifying
     * it per {@code justify}. Shared by {@link ScaleSlider} and any button/label
     * that needs the same "shrink to fit, then marquee" behaviour.
     */
    public static void drawFittedText(Justify justify, GuiGraphicsExtractor graphics, Font font,
            Component text, int left, int top, int right, int bottom, int color) {
        if ((color >>> 24) == 0) {
            color = ARGB.opaque(color);
        }
        int textWidth = font.width(text);
        int textY = (top + bottom - font.lineHeight) / 2;
        int available = right - left;

        if (textWidth <= available) {
            int x = switch (justify) {
                case CENTER -> left + (available - textWidth) / 2;
                case LEFT -> left;
            };
            graphics.text(font, text, x, textY, color, false);
            return;
        }

        // Oscillating scroll, matching vanilla's own scrollable-label behaviour.
        int overflow = textWidth - available;
        double millis = Util.getMillis() / 1000.0;
        double period = Math.max(overflow * 0.5, 3.0);
        double factor = Math.sin(Math.PI / 2.0 * Math.cos(Math.PI * 2.0 * millis / period)) / 2.0 + 0.5;
        int scrollX = (int) Mth.lerp(factor, 0.0, overflow);

        graphics.enableScissor(left, top, right, bottom);
        FormattedCharSequence sequence = text.getVisualOrderText();
        graphics.text(font, sequence, left - scrollX, textY, color, false);
        graphics.disableScissor();
    }

    // -------------------------------------------------------------------------
    // Entity preview
    // -------------------------------------------------------------------------

    /**
     * As
     * {@link #drawScaledEntityPreview(GuiGraphicsExtractor, int, int, int, int, int, float, float, LivingEntity)},
     * but overrides the rendered entity's scale instead of using its live
     * {@code minecraft:scale} attribute value.
     *
     * @param lockedScale if non-null, the entity is rendered at this scale
     *                    regardless of its actual current scale (1.0 = the
     *                    entity's unscaled default size, 2.0 = double,
     *                    0.5 = half, etc). If null, behaves identically to
     *                    the other overload — the entity's true current scale
     *                    is shown, so external size changes (e.g. from
     *                    another mod) are reflected live.
     */
    public static void drawScaledEntityPreview(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2,
            int size, float mouseX, float mouseY, LivingEntity entity, @Nullable Float lockedScale) {
        float centerX = (x1 + x2) / 2.0F;
        float centerY = (y1 + y2) / 2.0F;
        float yaw = (float) Math.atan((centerX - mouseX) / 40.0F);
        float pitch = (float) Math.atan((centerY - mouseY) / 40.0F);

        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf pitchRotation = new Quaternionf().rotateX(pitch * 20.0F * (float) (Math.PI / 180.0));
        rotation.mul(pitchRotation);

        Minecraft minecraft = Minecraft.getInstance();
        EntityRenderState state = minecraft.getEntityRenderDispatcher().extractEntity(entity,
                minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180.0F + yaw * 20.0F;
            living.yRot = yaw * 20.0F;
            living.xRot = living.pose != Pose.FALL_FLYING ? -pitch * 20.0F : 0.0F;
            if (lockedScale != null) {
                // Overrides the real attribute-driven scale so this preview stays
                // fixed regardless of what any other mod does to the entity's
                // actual size (e.g. Proportionality's minecraft:scale changes).
                living.scale = lockedScale;
            }
            // Otherwise deliberately left untouched: this is the one place we
            // WANT the real scale attribute to show, so the preview reflects the
            // slider's actual effect on the player's size.
        }

        Vector3f translation = new Vector3f(0.0F, state.boundingBoxHeight / 2.0F + ENTITY_PREVIEW_Y_OFFSET, 0.0F);
        graphics.entity(state, size, translation, rotation, pitchRotation, x1, y1, x2, y2);
    }

    /**
     * Overload for callers that don't need a locked scale — behaves exactly as
     * before.
     */
    public static void drawScaledEntityPreview(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2,
            int size, float mouseX, float mouseY, LivingEntity entity) {
        drawScaledEntityPreview(graphics, x1, y1, x2, y2, size, mouseX, mouseY, entity, null);
    }
}
