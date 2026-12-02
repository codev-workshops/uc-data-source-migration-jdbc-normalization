package com.workshop.loanservice.migration.perf;

import com.workshop.loanservice.migration.utility.CheckResult;
import com.workshop.loanservice.migration.utility.MigrationRun;
import com.workshop.loanservice.migration.utility.MigrationRunner;
import com.workshop.loanservice.migration.perf.PerfDataGenerator.Tier;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** R4 test-data rule for the benchmark generator, in the default build: its rows migrate with zero rejections. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "app.migration.enabled=true",
        "spring.jpa.show-sql=false",
        "app.migration.report-dir=target/perf-data-it/reports",
        "app.migration.audit-log=target/perf-data-it/migration-audit.log",
        "app.backup.dir=target/perf-data-it/backups"})
class PerfDataMigrationIT extends IsolatedDatabaseTest {

    @Autowired
    MigrationRunner runner;
    @Autowired
    @Qualifier("legacyDataSource")
    DataSource legacyDataSource;

    @Test
    void generatedDataMigratesWithZeroRejectionsAndNoFindings() {
        PerfDataGenerator generator = new PerfDataGenerator();
        generator.write(new JdbcTemplate(legacyDataSource),
                generator.generate(new Tier("tiny", 60, 6, 120, 12), PerfDataGenerator.SEED));

        assertThat(runner.migrate()).isZero();
        MigrationRun run = runner.lastRun();
        assertThat(run.rejections()).isEmpty();
        assertThat(run.dataQuality()).isEmpty();
        assertThat(run.checks()).allMatch(CheckResult::passed);
        assertThat(run.checks()).extracting(CheckResult::id)
                .contains("I1", "I2", "I3", "I4", "I5", "I6", "I7", "I8", "I9", "I10", "I11", "DQ1");
        assertThat(run.counts().get("CDW_PMT_HIST")).containsEntry("inserted", 1_440);
    }
}
