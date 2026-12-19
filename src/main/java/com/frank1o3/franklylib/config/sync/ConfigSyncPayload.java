package com.frank1o3.franklylib.config.sync;

import com.frank1o3.franklylib.FranklyLib;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.Objects;

/** Server response containing only explicitly synchronized config fields. */
public record ConfigSyncPayload(
        Identifier configId,
        int schemaVersion,
        ConfigSyncStatus status,
        String json) implements CustomPacketPayload {

    static final int MAX_JSON_CHARS = 262_144;
    public static final Type<ConfigSyncPayload> TYPE = new Type<>(FranklyLib.id("config_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeIdentifier(payload.configId());
                buffer.writeVarInt(payload.schemaVersion());
                buffer.writeByte(payload.status().ordinal());
                buffer.writeUtf(payload.json(), MAX_JSON_CHARS);
            },
            buffer -> new ConfigSyncPayload(
                    buffer.readIdentifier(),
                    buffer.readVarInt(),
                    readStatus(buffer.readUnsignedByte()),
                    buffer.readUtf(MAX_JSON_CHARS)));

    public ConfigSyncPayload {
        Objects.requireNonNull(configId, "configId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(json, "json");
        if (json.length() > MAX_JSON_CHARS) {
            throw new IllegalArgumentException("Config sync payload exceeds " + MAX_JSON_CHARS + " characters");
        }
    }

    private static ConfigSyncStatus readStatus(int ordinal) {
        ConfigSyncStatus[] statuses = ConfigSyncStatus.values();
        if (ordinal < 0 || ordinal >= statuses.length) {
            throw new IllegalArgumentException("Unknown config sync status " + ordinal);
        }
        return statuses[ordinal];
    }

    @Override
    public Type<ConfigSyncPayload> type() {
        return TYPE;
    }
}
