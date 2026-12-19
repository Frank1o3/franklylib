package com.frank1o3.franklylib.config;

/**
 * Declares the intended ownership or use of a configuration.
 *
 * <p>The scope is descriptive metadata; it does not select a storage path,
 * synchronize values, or decide which side is authoritative.
 */
public enum ConfigScope {
    CLIENT,
    SERVER,
    COMMON,
    WORLD,
    PROFILE
}
