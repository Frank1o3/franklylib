package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

/** Lets a composite widget route hover priority to its own topmost child. */
@Environment(EnvType.CLIENT)
public interface FranklyHoverContainer {
    boolean containsHoverTarget(Object widget, double mouseX, double mouseY);
}
