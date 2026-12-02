package com.workshop.loanservice.migration.utility;

import java.util.Map;

/** {@code manifest.json} of one backup: file hashes, legacy snapshot and modern row counts (section 4.7). */
public record BackupManifest(String runId, String createdAt, String sourceCommit, String h2Version, String directory,
                             Map<String, FileEntry> files, Map<String, Object> legacy, Map<String, Long> modernCounts) {

    public record FileEntry(String sha256, long bytes) {
    }
}
