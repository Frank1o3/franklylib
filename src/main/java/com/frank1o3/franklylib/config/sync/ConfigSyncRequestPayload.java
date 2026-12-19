package com.frank1o3.franklylib.config.sync;

import com.frank1o3.franklylib.FranklyLib;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Requests an opt-in server-authoritative config snapshot; it carries no client values. */
public record ConfigSyncRequestPayload(Identifier configId, int schemaVersion) implements CustomPacketPayload {

    public static final Type<ConfigSyncRequestPayload> TYPE = new Type<>(FranklyLib.id("config_sync_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigSyncRequestPayload> CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeIdentifier(payload.configId());
                buffer.writeVarInt(payload.schemaVersion());
            },
            buffer -> new ConfigSyncRequestPayload(buffer.readIdentifier(), buffer.readVarInt()));

    @Override
    public Type<ConfigSyncRequestPayload> type() {
        return TYPE;
    }
}
