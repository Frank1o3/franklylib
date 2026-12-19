package com.frank1o3.franklylib.client.config;

import com.frank1o3.franklylib.config.ConfigValidationResult;
import com.frank1o3.franklylib.config.FranklyConfigHolder;
import com.frank1o3.franklylib.config.sync.ConfigSyncPayload;
import com.frank1o3.franklylib.config.sync.ConfigSyncRequestPayload;
import com.frank1o3.franklylib.config.sync.ConfigSyncResult;
import com.frank1o3.franklylib.config.sync.ConfigSyncStatus;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Client-side registration and request API for server-authoritative snapshots. */
@Environment(EnvType.CLIENT)
public final class ConfigSyncClient {

    private static final Logger LOGGER = LoggerFactory.getLogger("franklylib/config-sync");
    private static final Map<Identifier, ClientConfig<?>> CLIENT_CONFIGS = new ConcurrentHashMap<>();
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();

    private ConfigSyncClient() {
    }

    /** Registers the clientbound payload receiver. Called by FranklyLibClient. */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPayload.TYPE,
                (payload, context) -> receive(payload));
    }

    /**
     * Registers the local schema used to validate an incoming server snapshot.
     * The callback receives a validated copy; the holder is not modified or
     * marked dirty by synchronization.
     */
    public static <T> void registerConfig(Identifier configId, FranklyConfigHolder<T> holder,
            Consumer<ConfigSyncResult<T>> callback) {
        Objects.requireNonNull(configId, "configId");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(callback, "callback");
        if (!REGISTERED.get()) {
            throw new IllegalStateException("Call ConfigSyncClient.register() before registering client configs");
        }
        if (!holder.hasSynchronizedEntries()) {
            throw new IllegalArgumentException("Config " + configId + " has no @ConfigEntry(sync = true) fields");
        }
        if (CLIENT_CONFIGS.putIfAbsent(configId, new ClientConfig<>(configId, holder, callback)) != null) {
            throw new IllegalArgumentException("A client config is already registered as " + configId);
        }
    }

    /** Removes a client config registration. */
    public static void unregisterConfig(Identifier configId) {
        CLIENT_CONFIGS.remove(configId);
    }

    /** Requests the registered config from the connected server. */
    public static void request(Identifier configId) {
        ClientConfig<?> config = CLIENT_CONFIGS.get(configId);
        if (config == null) {
            throw new IllegalArgumentException("No client config is registered as " + configId);
        }
        if (!ClientPlayNetworking.canSend(ConfigSyncRequestPayload.TYPE)) {
            throw new IllegalStateException("The connected server does not support FranklyLib config sync requests");
        }
        ClientPlayNetworking.send(new ConfigSyncRequestPayload(configId, config.schemaVersion()));
    }

    private static void receive(ConfigSyncPayload payload) {
        ClientConfig<?> config = CLIENT_CONFIGS.get(payload.configId());
        if (config == null) {
            LOGGER.warn("Received config sync for unregistered config {}", payload.configId());
            return;
        }
        config.receive(payload);
    }

    private static final class ClientConfig<T> {
        private final Identifier configId;
        private final FranklyConfigHolder<T> holder;
        private final Consumer<ConfigSyncResult<T>> callback;

        private ClientConfig(Identifier configId, FranklyConfigHolder<T> holder,
                Consumer<ConfigSyncResult<T>> callback) {
            this.configId = configId;
            this.holder = holder;
            this.callback = callback;
        }

        private int schemaVersion() {
            return holder.schemaVersion();
        }

        private void receive(ConfigSyncPayload payload) {
            if (payload.status() != ConfigSyncStatus.SYNCHRONIZED) {
                dispatch(new ConfigSyncResult<>(configId, payload.status(), null, null,
                        "Server did not provide a synchronized config"));
                return;
            }
            if (payload.schemaVersion() != holder.schemaVersion()) {
                dispatch(new ConfigSyncResult<>(configId, ConfigSyncStatus.INCOMPATIBLE,
                        null, null, "Server and client config schema versions differ"));
                return;
            }

            JsonObject json;
            try {
                json = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (JsonParseException | IllegalStateException exception) {
                dispatch(new ConfigSyncResult<>(configId, ConfigSyncStatus.INVALID_CONFIG,
                        null, null, "Server config snapshot is not a JSON object"));
                return;
            }

            ConfigValidationResult<T> validation = holder.validateSynchronizedSnapshot(json);
            if (!validation.isValid()) {
                dispatch(new ConfigSyncResult<>(configId, ConfigSyncStatus.INVALID_CONFIG,
                        null, validation, "Server config snapshot failed client-side validation"));
                return;
            }
            dispatch(new ConfigSyncResult<>(configId, ConfigSyncStatus.SYNCHRONIZED,
                    validation.value(), validation, null));
        }

        private void dispatch(ConfigSyncResult<T> result) {
            try {
                callback.accept(result);
            } catch (RuntimeException exception) {
                LOGGER.error("Config sync callback failed for {}", configId, exception);
            }
        }
    }
}
