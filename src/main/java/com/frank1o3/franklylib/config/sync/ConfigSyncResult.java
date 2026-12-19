package com.frank1o3.franklylib.config.sync;

import com.frank1o3.franklylib.config.ConfigValidationResult;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** A server response and its locally validated, non-persistent configuration value. */
public record ConfigSyncResult<T>(
        Identifier configId,
        ConfigSyncStatus status,
        @Nullable T config,
        @Nullable ConfigValidationResult<T> validation,
        @Nullable String message) {
}
