package com.frank1o3.franklylib.config;

import java.nio.file.Path;
import java.time.Instant;

/** Details of the most recently completed schema migration. */
public record ConfigMigrationStatus(int fromVersion, int toVersion, Path backupPath, Instant completedAt) {
}
