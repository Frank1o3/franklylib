package com.frank1o3.franklylib.config.sync;

/** Result of an explicit server-to-client configuration sync request. */
public enum ConfigSyncStatus {
    SYNCHRONIZED,
    UNKNOWN_CONFIG,
    DENIED,
    INCOMPATIBLE,
    INVALID_CONFIG,
    RATE_LIMITED
}
