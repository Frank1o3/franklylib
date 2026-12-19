package com.frank1o3.franklylib.client.gui.config;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.components.AbstractWidget;

/** Creates an editor widget for one config entry. */
@Environment(EnvType.CLIENT)
@FunctionalInterface
public interface ConfigWidgetProvider {

    AbstractWidget create(ConfigWidgetContext context);
}
