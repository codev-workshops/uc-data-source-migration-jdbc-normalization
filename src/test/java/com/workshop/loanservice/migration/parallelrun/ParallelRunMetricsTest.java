package com.workshop.loanservice.migration.parallelrun;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ParallelRunMetricsTest {

    @Test
    void timingsAreKeptPerSide() {
        ParallelRunMetrics metrics = new ParallelRunMetrics();
        metrics.time(MigrationRoute.BOTH_RETURN_LEGACY, "getAllLoans", MigrationRoute.Side.LEGACY, 1_000_000, false);
        metrics.time(MigrationRoute.BOTH_RETURN_LEGACY, "getAllLoans", MigrationRoute.Side.MODERN, 3_000_000, true);
        var op = metrics.snapshot().get("BOTH_RETURN_LEGACY").get("getAllLoans");
        assertThat((java.util.Map<String, Object>) op.get("legacy")).containsEntry("maxMs", 1.0).containsEntry("errors", 0L);
        assertThat((java.util.Map<String, Object>) op.get("modern")).containsEntry("maxMs", 3.0).containsEntry("errors", 1L);
        assertThat(metrics.errors()).isEqualTo(1);
    }
}
