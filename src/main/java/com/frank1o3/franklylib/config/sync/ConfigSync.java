package com.frank1o3.franklylib.config.sync;

import com.frank1o3.franklylib.config.ConfigValidationException;
import com.frank1o3.franklylib.config.FranklyConfigHolder;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Optional, opt-in, server-authoritative config synchronization.
 *
 * <p>Requests contain only a config id and schema version; clients cannot
 * submit config values through this protocol.
 */
public final class ConfigSync {

    private static final Logger LOGGER = LoggerFactory.getLogger("franklylib/config-sync");
    private static final long REQUEST_INTERVAL_NANOS = 500_000_000L;
    private static final Map<Identifier, ServerConfig> SERVER_CONFIGS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_REQUESTS = new ConcurrentHashMap<>();
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    private ConfigSync() {
    }

    /** Registers the shared payload types and the server request receiver. Called by FranklyLib. */
    public static void registerCommon() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        PayloadTypeRegistry.serverboundPlay().register(
                ConfigSyncRequestPayload.TYPE, ConfigSyncRequestPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ConfigSyncPayload.TYPE, ConfigSyncPayload.CODEC);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID playerId = handler.player.getUUID();
            LAST_REQUESTS.remove(playerId);
        });
        ServerPlayNetworking.registerGlobalReceiver(ConfigSyncRequestPayload.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            if (!allowRequest(player.getUUID())) {
                sendResponse(player, payload.configId(), -1, ConfigSyncStatus.RATE_LIMITED, "");
                return;
            }
            ServerConfig config = SERVER_CONFIGS.get(payload.configId());
            if (config == null) {
                sendResponse(player, payload.configId(), -1, ConfigSyncStatus.UNKNOWN_CONFIG, "");
                return;
            }
            if (!canRead(config, player, payload.configId())) {
                sendResponse(player, payload.configId(), -1, ConfigSyncStatus.DENIED, "");
                return;
            }
            if (payload.schemaVersion() != config.holder().schemaVersion()) {
                sendResponse(player, payload.configId(), config.holder().schemaVersion(),
                        ConfigSyncStatus.INCOMPATIBLE, "");
                return;
            }
            sendSnapshot(player, payload.configId(), config);
        });
    }

    /**
     * Registers an authoritative server config that clients may request.
     * Only entries marked {@code @ConfigEntry(sync = true)} are included.
     */
    public static void registerServerConfig(Identifier configId, FranklyConfigHolder<?> holder) {
        registerServerConfig(configId, holder, player -> true);
    }

    /**
     * Registers an authoritative server config with a read-permission check.
     * The predicate is evaluated on the server thread for every request.
     */
    public static void registerServerConfig(Identifier configId, FranklyConfigHolder<?> holder,
            Predicate<ServerPlayer> canRead) {
        Objects.requireNonNull(configId, "configId");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(canRead, "canRead");
        if (!REGISTERED.get()) {
            throw new IllegalStateException("Call ConfigSync.registerCommon() before registering server configs");
        }
        if (!holder.hasSynchronizedEntries()) {
            throw new IllegalArgumentException("Config " + configId + " has no @ConfigEntry(sync = true) fields");
        }
        if (SERVER_CONFIGS.putIfAbsent(configId, new ServerConfig(holder, canRead)) != null) {
            throw new IllegalArgumentException("A server config is already registered as " + configId);
        }
    }

    /** Removes a server config registration. */
    public static void unregisterServerConfig(Identifier configId) {
        SERVER_CONFIGS.remove(configId);
    }

    /**
     * Sends the current authoritative snapshot to one player. Invoke from the
     * server thread; use this for join-time delivery or subsequent updates.
     */
    public static ConfigSyncStatus send(ServerPlayer player, Identifier configId) {
        ServerConfig config = SERVER_CONFIGS.get(configId);
        if (config == null) {
            return ConfigSyncStatus.UNKNOWN_CONFIG;
        }
        if (!canRead(config, player, configId)) {
            return ConfigSyncStatus.DENIED;
        }
        return sendSnapshot(player, configId, config);
    }

    private static ConfigSyncStatus sendSnapshot(ServerPlayer player, Identifier configId, ServerConfig config) {
        if (!ServerPlayNetworking.canSend(player, ConfigSyncPayload.TYPE)) {
            return ConfigSyncStatus.INCOMPATIBLE;
        }
        try {
            String json = config.holder().synchronizedSnapshot().toString();
            if (json.length() > ConfigSyncPayload.MAX_JSON_CHARS) {
                LOGGER.warn("Config sync payload for {} exceeds the maximum size", configId);
                sendResponse(player, configId, config.holder().schemaVersion(), ConfigSyncStatus.INVALID_CONFIG, "");
                return ConfigSyncStatus.INVALID_CONFIG;
            }
            sendResponse(player, configId, config.holder().schemaVersion(), ConfigSyncStatus.SYNCHRONIZED, json);
            return ConfigSyncStatus.SYNCHRONIZED;
        } catch (ConfigValidationException exception) {
            LOGGER.warn("Refusing to sync invalid config {}: {}", configId, exception.getMessage());
            sendResponse(player, configId, config.holder().schemaVersion(), ConfigSyncStatus.INVALID_CONFIG, "");
            return ConfigSyncStatus.INVALID_CONFIG;
        }
    }

    private static void sendResponse(ServerPlayer player, Identifier configId, int schemaVersion,
            ConfigSyncStatus status, String json) {
        if (ServerPlayNetworking.canSend(player, ConfigSyncPayload.TYPE)) {
            ServerPlayNetworking.send(player,
                    new ConfigSyncPayload(configId, schemaVersion, status, json));
        }
    }

    private static boolean canRead(ServerConfig config, ServerPlayer player, Identifier configId) {
        try {
            return config.canRead().test(player);
        } catch (RuntimeException exception) {
            LOGGER.error("Config sync read-permission check failed for {}; denying access", configId, exception);
            return false;
        }
    }

    private static boolean allowRequest(UUID playerId) {
        long now = System.nanoTime();
        AtomicBoolean allowed = new AtomicBoolean();
        LAST_REQUESTS.compute(playerId, (ignored, previous) -> {
            if (previous == null || now - previous >= REQUEST_INTERVAL_NANOS) {
                allowed.set(true);
                return now;
            }
            return previous;
        });
        return allowed.get();
    }

    private record ServerConfig(FranklyConfigHolder<?> holder, Predicate<ServerPlayer> canRead) {
    }
}
