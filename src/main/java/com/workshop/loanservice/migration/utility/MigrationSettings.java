package com.workshop.loanservice.migration.utility;

import java.nio.file.Path;

/** {@code app.migration.*} and {@code app.backup.*}, from {@code migration/migration.properties}. */
public class MigrationSettings {

    private Path reportDir = Path.of("migration-reports");
    private Path auditLog = Path.of("logs", "migration-audit.log");
    private Path approvedRejections;
    private final Backup backup = new Backup();

    public static class Backup {
        private Path dir = Path.of("backups");
        private boolean required = true;
        private Path restoreFrom;

        public Path getDir() { return dir; }
        public void setDir(Path dir) { this.dir = dir; }
        public boolean isRequired() { return required; }
        public void setRequired(boolean required) { this.required = required; }
        public Path getRestoreFrom() { return restoreFrom; }
        public void setRestoreFrom(Path restoreFrom) { this.restoreFrom = restoreFrom; }
    }

    public Path getReportDir() { return reportDir; }
    public void setReportDir(Path reportDir) { this.reportDir = reportDir; }
    public Path getAuditLog() { return auditLog; }
    public void setAuditLog(Path auditLog) { this.auditLog = auditLog; }
    public Path getApprovedRejections() { return approvedRejections; }
    public void setApprovedRejections(Path approvedRejections) { this.approvedRejections = approvedRejections; }
    public Backup getBackup() { return backup; }
}
