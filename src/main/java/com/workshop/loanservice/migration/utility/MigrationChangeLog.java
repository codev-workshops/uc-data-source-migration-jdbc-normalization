package com.workshop.loanservice.migration.utility;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Records every data change of a run (section 4.4) in the run, the {@code MIGRATION_AUDIT} logger and,
 * at the end, {@code migration-changes.csv} and {@code migration.log}. SSN, email and phone values are masked.
 */
public class MigrationChangeLog {

    public static final String AUDIT_LOGGER = "MIGRATION_AUDIT";
    static final Set<String> MASKED_COLUMNS = Set.of("BORR_SSN_ENCR", "BORR_SSN_LST4", "BORR_EMAIL_ADDR", "BORR_PH_NBR");
    static final String MASK = "****";

    private static final Logger AUDIT = LoggerFactory.getLogger(AUDIT_LOGGER);

    public void record(MigrationRun run, String table, String key, String column, String legacyValue,
                       String storedValue, String change, String reason) {
        boolean masked = column != null && MASKED_COLUMNS.contains(column);
        Change entry = new Change(run.runId(), table, key, column, masked ? mask(legacyValue) : legacyValue,
                masked ? mask(storedValue) : storedValue, change, reason);
        run.changes().add(entry);
        audit(run, "CHANGE " + entry.csv());
    }

    public void audit(MigrationRun run, String message) {
        run.auditLines().add(message);
        AUDIT.info("run={} {}", run.runId(), message);
    }

    public void write(MigrationRun run, Path dir) throws IOException {
        Files.createDirectories(dir);
        List<String> csv = new ArrayList<>();
        csv.add(Change.HEADER);
        run.changes().forEach(change -> csv.add(change.csv()));
        Files.write(dir.resolve("migration-changes.csv"), csv, StandardCharsets.UTF_8);
        Files.write(dir.resolve("migration.log"), run.auditLines(), StandardCharsets.UTF_8);
    }

    static String mask(String value) {
        return value == null ? null : MASK;
    }
}
