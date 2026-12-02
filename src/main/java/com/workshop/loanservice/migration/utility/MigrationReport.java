package com.workshop.loanservice.migration.utility;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** {@code migration-report.json}: counts, rejections, conversions, payment IDs, checks and data quality. */
public class MigrationReport {

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public void write(MigrationRun run, Path dir, Predicate<Rejection> operational) throws IOException {
        Files.createDirectories(dir);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("runId", run.runId());
        report.put("startedAt", run.startedAt().toString());
        report.put("finishedAt", Instant.now().toString());
        report.put("status", run.status());
        report.put("exitCode", run.exitCode());
        report.put("certification", "This run certifies the migration only for the data it read: " + run.counts()
                + ". Any other data, including production, needs its own flawless run (R4).");
        report.put("tables", run.counts());
        report.put("rejections", run.rejections().stream().map(r -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("table", r.table());
            entry.put("legacyKey", r.legacyKey());
            entry.put("change", r.change());
            entry.put("reasons", r.reasons());
            entry.put("operational", operational.test(r));
            MigrationRun.Approval approval = run.approval(r.table(), r.legacyKey());
            entry.put("category", approval == null ? null : approval.category());
            entry.put("approver", approval == null ? null : approval.approver());
            return entry;
        }).toList());
        Map<String, Object> ids = new LinkedHashMap<>();
        ids.put("derived", run.insertedPaymentIds().size() - run.generatedPaymentIds().size());
        ids.put("generated", run.generatedPaymentIds());
        ids.put("identityRestartedWith", run.identityRestarts());
        report.put("paymentIds", ids);
        report.put("standardConversions", run.conversions());
        report.put("changeCounts", run.changes().stream()
                .collect(java.util.stream.Collectors.groupingBy(Change::change, java.util.TreeMap::new,
                        java.util.stream.Collectors.counting())));
        report.put("checks", run.checks());
        report.put("dataQuality", run.dataQuality());
        report.put("backup", run.backup() == null ? null : Map.of("directory", run.backup().directory(), "files", run.backup().files()));
        report.put("errors", run.errors());
        json.writeValue(dir.resolve("migration-report.json").toFile(), report);
        if (run.backup() != null) {
            json.writeValue(dir.resolve("backup-manifest.json").toFile(), run.backup());
        }
    }

    static List<String> fileNames() {
        return List.of("migration-report.json", "migration-changes.csv", "migration.log", "backup-manifest.json");
    }
}
