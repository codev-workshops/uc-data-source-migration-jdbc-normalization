package com.workshop.loanservice.migration.utility;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Everything one {@code --migrate} run read, wrote, rejected, logged and checked. */
public class MigrationRun {

    public static final String COMMITTED = "COMMITTED";
    public static final String ROLLED_BACK = "ROLLED_BACK";
    public static final String NOT_STARTED = "NOT_STARTED";
    public static final String RESTORED = "RESTORED";
    public static final String FAILED = "FAILED";

    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private final String runId;
    private final Instant startedAt = Instant.now();
    private final Map<String, List<Map<String, Object>>> legacyRows = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> counts = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> conversions = new TreeMap<>();
    private final List<Change> changes = new ArrayList<>();
    private final List<String> auditLines = new ArrayList<>();
    private final List<Rejection> rejections = new ArrayList<>();
    private final Map<String, Long> insertedPaymentIds = new LinkedHashMap<>();
    private final Map<String, String> generatedPaymentIds = new LinkedHashMap<>();
    private final Map<String, Long> identityRestarts = new LinkedHashMap<>();
    private final List<CheckResult> checks = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();
    private final List<DataQualityRules.Finding> dataQuality = new ArrayList<>();
    private Map<String, Approval> approvals = Map.of();
    private BackupManifest backup;
    private Path reportDir;
    private String status = NOT_STARTED;
    private int exitCode = 1;
    private boolean dataQualityRecorded;

    public record Approval(String category, String approver) {
    }

    public MigrationRun() {
        this.runId = RUN_ID.format(startedAt);
    }

    public String runId() { return runId; }
    public Instant startedAt() { return startedAt; }
    public List<Change> changes() { return changes; }
    public List<String> auditLines() { return auditLines; }
    public List<Rejection> rejections() { return rejections; }
    public Map<String, Long> insertedPaymentIds() { return insertedPaymentIds; }
    public Map<String, String> generatedPaymentIds() { return generatedPaymentIds; }
    public Map<String, Long> identityRestarts() { return identityRestarts; }
    public List<CheckResult> checks() { return checks; }
    public List<String> errors() { return errors; }
    public List<DataQualityRules.Finding> dataQuality() { return dataQuality; }
    public Map<String, Map<String, Integer>> counts() { return counts; }
    public Map<String, Map<String, Integer>> conversions() { return conversions; }
    public BackupManifest backup() { return backup; }
    public void backup(BackupManifest backup) { this.backup = backup; }
    public Path reportDir() { return reportDir; }
    public void reportDir(Path reportDir) { this.reportDir = reportDir; }
    public String status() { return status; }
    public void status(String status) { this.status = status; }
    public int exitCode() { return exitCode; }
    public void exitCode(int exitCode) { this.exitCode = exitCode; }
    public Map<String, Approval> approvals() { return approvals; }
    public void approvals(Map<String, Approval> approvals) { this.approvals = approvals; }
    public boolean dataQualityRecorded() { return dataQualityRecorded; }
    public void dataQualityRecorded(boolean recorded) { this.dataQualityRecorded = recorded; }

    public void legacyRows(String table, List<Map<String, Object>> rows) {
        legacyRows.put(table, rows);
    }

    public List<Map<String, Object>> legacyRows(String table) {
        return legacyRows.getOrDefault(table, List.of());
    }

    public void count(String table, String counter) {
        counts.computeIfAbsent(table, t -> new LinkedHashMap<>()).merge(counter, 1, Integer::sum);
    }

    public void setCount(String table, String counter, int value) {
        counts.computeIfAbsent(table, t -> new LinkedHashMap<>()).put(counter, value);
    }

    public void conversion(String column, String kind) {
        conversions.computeIfAbsent(column, c -> new TreeMap<>()).merge(kind, 1, Integer::sum);
    }

    public void reject(Rejection rejection) {
        rejections.add(rejection);
        count(rejection.table(), rejection.change());
    }

    public Set<String> rejectedKeys(String table) {
        return rejections.stream()
                .filter(r -> r.table().equals(table) && !r.change().equals("DUPLICATE_SKIPPED"))
                .map(Rejection::legacyKey)
                .collect(Collectors.toSet());
    }

    public long rejectedCount(String table) {
        return rejections.stream().filter(r -> r.table().equals(table)).count();
    }

    public boolean checksPassed() {
        return errors.isEmpty() && checks.stream().allMatch(CheckResult::passed);
    }

    public Approval approval(String table, String key) {
        return approvals.get(table + "|" + key);
    }
}
