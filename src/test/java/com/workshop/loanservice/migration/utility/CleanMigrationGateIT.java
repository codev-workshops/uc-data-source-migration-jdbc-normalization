package com.workshop.loanservice.migration.utility;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R4 go-live gate on the unmodified seed data: exit 0, no rejected or skipped rows, every check passes and the
 * change log holds only the DATA_QUALITY lines of the seed baseline (DQ1).
 */
class CleanMigrationGateIT extends MigrationTestSupport {

    @Test
    void seedDataMigratesFlawlessly() throws Exception {
        assertThat(runner.migrate()).isZero();
        MigrationRun run = runner.lastRun();
        assertThat(run.status()).isEqualTo(MigrationRun.COMMITTED);
        assertThat(run.errors()).isEmpty();
        assertThat(run.rejections()).isEmpty();
        assertThat(run.checks()).allSatisfy(c -> assertThat(c.passed()).as(c.id() + " " + c.failures()).isTrue());
        assertThat(checks().keySet()).contains("KL9-REC-TYPE", "D4-COPIED-NAMES", "I1", "I2", "I3", "I4", "I5", "I6",
                "I7", "I8", "I9", "I10", "I11", "DQ1");

        List<String> baseline = new ClassPathResource("migration/data-quality-baseline.csv")
                .getContentAsString(StandardCharsets.UTF_8).lines().skip(1).toList();
        assertThat(run.changes()).allSatisfy(c -> assertThat(c.change()).isEqualTo("DATA_QUALITY"));
        assertThat(run.changes().stream().map(c -> c.table() + "," + c.legacyKey() + "," + c.reason()))
                .containsExactlyInAnyOrderElementsOf(baseline);
        assertThat(file("migration-report.json")).contains("certifies the migration only for the data it read");
        assertThat(file("migration-changes.csv")).startsWith(Change.HEADER);
    }
}
