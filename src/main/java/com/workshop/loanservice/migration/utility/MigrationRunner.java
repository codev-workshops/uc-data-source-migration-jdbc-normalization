package com.workshop.loanservice.migration.utility;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code --migrate} utility (section 4.4): schema-version check, verified backup, migration in one
 * transaction, checks before commit, change log, commit, identity restart, I9, report. Exit 0 only when all pass.
 */
public class MigrationRunner implements ApplicationRunner, ExitCodeGenerator {

    static final String SUPPORTED_SCHEMA_VERSION = "1";

    private final MigrationSettings settings;
    private final LegacyToModernMigrationService service;
    private final MigrationReconciliation reconciliation;
    private final DatabaseBackupService backups;
    private final MigrationChangeLog changeLog;
    private final MigrationReport report;
    private final JdbcTemplate modernJdbc;
    private final JdbcTemplate legacyJdbc;
    private final TransactionTemplate transaction;
    private int exitCode;
    private MigrationRun lastRun;

    public MigrationRunner(MigrationSettings settings, LegacyToModernMigrationService service,
                           MigrationReconciliation reconciliation, DatabaseBackupService backups,
                           MigrationChangeLog changeLog, MigrationReport report, JdbcTemplate modernJdbc,
                           JdbcTemplate legacyJdbc, TransactionTemplate transaction) {
        this.settings = settings;
        this.service = service;
        this.reconciliation = reconciliation;
        this.backups = backups;
        this.changeLog = changeLog;
        this.report = report;
        this.modernJdbc = modernJdbc;
        this.legacyJdbc = legacyJdbc;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (args.containsOption("migrate")) {
            Path restoreFrom = settings.getBackup().getRestoreFrom();
            exitCode = restoreFrom != null ? restore(restoreFrom) : migrate();
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    public MigrationRun lastRun() {
        return lastRun;
    }

    public int migrate() {
        MigrationRun run = start();
        boolean filesWritten = false;
        try {
            run.approvals(loadApprovals());
            String version = schemaVersion();
            if (!SUPPORTED_SCHEMA_VERSION.equals(version)) {
                run.errors().add("SCHEMA_VERSION: written for MODERN V" + SUPPORTED_SCHEMA_VERSION + ", found V" + version);
                return finish(run, false);
            }
            if (!backup(run)) {
                return finish(run, false);
            }
            Map<String, Object> legacyBefore = run.backup() != null ? run.backup().legacy() : LegacySnapshot.take(legacyJdbc);
            Boolean committed = transaction.execute(status -> {
                service.readLegacy(run);
                service.migrate(run);
                run.checks().addAll(reconciliation.beforeCommit(run, legacyBefore));
                recordDataQuality(run);
                if (!run.checksPassed()) {
                    status.setRollbackOnly();
                    return false;
                }
                writeChangeFiles(run);
                return true;
            });
            filesWritten = Boolean.TRUE.equals(committed);
            if (filesWritten) {
                run.status(MigrationRun.COMMITTED);
                service.restartIdentities(run);
                run.checks().add(reconciliation.identities());
            } else {
                run.status(MigrationRun.ROLLED_BACK);
            }
        } catch (RuntimeException e) {
            run.errors().add(e.getClass().getSimpleName() + ": " + e.getMessage());
            if (!MigrationRun.COMMITTED.equals(run.status())) {
                run.status(MigrationRun.ROLLED_BACK);
            }
        }
        return finish(run, filesWritten);
    }

    public int restore(Path dir) {
        MigrationRun run = start();
        try {
            BackupManifest manifest = backups.restore(dir);
            run.status(MigrationRun.RESTORED);
            changeLog.audit(run, "RESTORED MODERN from " + dir + " counts=" + manifest.modernCounts());
        } catch (IOException | RuntimeException e) {
            run.status(MigrationRun.FAILED);
            run.errors().add("RESTORE_FAILED: " + e.getMessage());
        }
        return finish(run, false);
    }

    private MigrationRun start() {
        MigrationRun run = new MigrationRun();
        lastRun = run;
        run.reportDir(settings.getReportDir().resolve(run.runId()).toAbsolutePath());
        changeLog.audit(run, "START");
        return run;
    }

    private boolean backup(MigrationRun run) {
        try {
            run.backup(backups.backup(settings.getBackup().getDir(), run.runId()));
            changeLog.audit(run, "BACKUP verified " + run.backup().directory());
            return true;
        } catch (IOException | RuntimeException e) {
            if (settings.getBackup().isRequired()) {
                run.errors().add("BACKUP_FAILED: " + e.getMessage());
                return false;
            }
            changeLog.audit(run, "BACKUP skipped (app.backup.required=false): " + e.getMessage());
            return true;
        }
    }

    private void recordDataQuality(MigrationRun run) {
        if (!run.dataQualityRecorded()) {
            run.dataQuality().forEach(f -> changeLog.record(run, f.table(), f.key(), null, null, null,
                    "DATA_QUALITY", f.rule() + ": " + f.detail()));
            run.dataQualityRecorded(true);
        }
    }

    private int finish(MigrationRun run, boolean filesWritten) {
        boolean success = run.checksPassed()
                && (MigrationRun.COMMITTED.equals(run.status()) || MigrationRun.RESTORED.equals(run.status()));
        run.exitCode(success ? 0 : 1);
        run.checks().stream().filter(c -> !c.passed())
                .forEach(c -> changeLog.audit(run, "CHECK FAILED " + c.id() + " " + c.failures()));
        changeLog.audit(run, "END status=" + run.status() + " exit=" + run.exitCode() + " errors=" + run.errors());
        if (!filesWritten) {
            try {
                writeChangeFiles(run);
            } catch (UncheckedIOException e) {
                run.errors().add("CHANGE_LOG_FAILED: " + e.getMessage());
                run.exitCode(1);
            }
        }
        try {
            report.write(run, run.reportDir(), r -> reconciliation.operational(r, legacyRows(run)));
        } catch (IOException | RuntimeException e) {
            run.errors().add("REPORT_FAILED: " + e.getMessage());
            run.exitCode(1);
        }
        return run.exitCode();
    }

    private Map<String, List<Map<String, Object>>> legacyRows(MigrationRun run) {
        Map<String, List<Map<String, Object>>> rows = new LinkedHashMap<>();
        LegacyToModernMigrationService.TABLES.forEach(t -> rows.put(t.legacy(), run.legacyRows(t.legacy())));
        return rows;
    }

    private void writeChangeFiles(MigrationRun run) {
        try {
            changeLog.write(run, run.reportDir());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write the change log to " + run.reportDir(), e);
        }
    }

    private String schemaVersion() {
        List<String> versions = modernJdbc.queryForList("SELECT \"version\" FROM MODERN.\"flyway_schema_history\""
                + " WHERE \"success\" = TRUE AND \"version\" IS NOT NULL ORDER BY \"installed_rank\" DESC", String.class);
        return versions.isEmpty() ? "none" : versions.get(0);
    }

    private Map<String, MigrationRun.Approval> loadApprovals() {
        Path file = settings.getApprovedRejections();
        Map<String, MigrationRun.Approval> approvals = new LinkedHashMap<>();
        if (file == null) {
            return approvals;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String[] parts = line.split(",", -1);
                if (line.isBlank() || line.startsWith("table,") || parts.length != 4) {
                    continue;
                }
                approvals.put(parts[0].strip() + "|" + parts[1].strip(),
                        new MigrationRun.Approval(parts[2].strip(), parts[3].strip()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read approved rejections " + file, e);
        }
        return approvals;
    }
}
