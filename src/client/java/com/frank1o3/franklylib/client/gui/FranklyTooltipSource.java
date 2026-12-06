package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** A widget that can provide a deferred, screen-topmost tooltip. */
@Environment(EnvType.CLIENT)
public interface FranklyTooltipSource {
    /** The optional tooltip text. Return {@code null} to disable it. */
    @Nullable Component getFranklyTooltip();

    /** Whether this tooltip should appear for the current pointer position. */
    boolean isFranklyTooltipHovered(double mouseX, double mouseY);
}
