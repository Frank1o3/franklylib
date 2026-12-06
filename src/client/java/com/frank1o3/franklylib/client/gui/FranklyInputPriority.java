package com.frank1o3.franklylib.client.gui;

import java.lang.ref.WeakReference;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/** Shares the topmost hovered widget selected by a {@link BaseFranklyScreen}. */
@Environment(EnvType.CLIENT)
public final class FranklyInputPriority {
    private static WeakReference<Screen> owner = new WeakReference<>(null);
    private static WeakReference<AbstractWidget> target = new WeakReference<>(null);
    private static double mouseX;
    private static double mouseY;

    private FranklyInputPriority() {
    }

    static void update(BaseFranklyScreen screen, @Nullable AbstractWidget hoveredWidget, double x, double y) {
        owner = new WeakReference<>(screen);
        target = new WeakReference<>(hoveredWidget);
        mouseX = x;
        mouseY = y;
    }

    /** Returns whether this widget is the topmost pointer target on the active Frankly screen. */
    public static boolean hasPriority(AbstractWidget widget) {
        Screen activeScreen = Minecraft.getInstance().gui.screen();
        if (!(activeScreen instanceof BaseFranklyScreen) || owner.get() != activeScreen) {
            return true;
        }
        AbstractWidget pointerTarget = target.get();
        if (pointerTarget == widget) {
            return true;
        }
        return pointerTarget instanceof FranklyHoverContainer container
                && container.containsHoverTarget(widget, mouseX, mouseY);
    }

    /** Returns the widget's vanilla hover state after applying screen-wide pointer priority. */
    public static boolean isHovered(AbstractWidget widget, boolean vanillaHovered) {
        return vanillaHovered && hasPriority(widget);
    }

    /** Keeps keyboard focus styling while suppressing hover styling on covered widgets. */
    public static boolean isHoveredOrFocused(AbstractWidget widget, boolean vanillaHovered, boolean focused) {
        return focused || isHovered(widget, vanillaHovered);
    }
}
