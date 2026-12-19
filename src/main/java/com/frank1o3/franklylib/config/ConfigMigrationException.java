package com.frank1o3.franklylib.config;

/** Indicates that a config file cannot be safely migrated or overwritten. */
public final class ConfigMigrationException extends RuntimeException {

    private final int fileVersion;
    private final int supportedVersion;
    private final boolean forwardVersion;

    public ConfigMigrationException(String message, int fileVersion, int supportedVersion) {
        this(message, fileVersion, supportedVersion, false, null);
    }

    public ConfigMigrationException(String message, int fileVersion, int supportedVersion, Throwable cause) {
        this(message, fileVersion, supportedVersion, false, cause);
    }

    public ConfigMigrationException(String message, int fileVersion, int supportedVersion, boolean forwardVersion) {
        this(message, fileVersion, supportedVersion, forwardVersion, null);
    }

    private ConfigMigrationException(String message, int fileVersion, int supportedVersion,
            boolean forwardVersion, Throwable cause) {
        super(message, cause);
        this.fileVersion = fileVersion;
        this.supportedVersion = supportedVersion;
        this.forwardVersion = forwardVersion;
    }

    public int fileVersion() {
        return fileVersion;
    }

    public int supportedVersion() {
        return supportedVersion;
    }

    public boolean isForwardVersion() {
        return forwardVersion;
    }
}
