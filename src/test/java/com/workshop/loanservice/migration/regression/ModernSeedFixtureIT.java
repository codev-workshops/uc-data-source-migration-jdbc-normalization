package com.workshop.loanservice.migration.regression;

import com.workshop.loanservice.migration.utility.MigrationRunner;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The modern seed fixture used by {@code ModernApiRegressionIT} must equal what {@code --migrate} produces from the
 * legacy seed, so the modern regression keeps running unchanged after the migration code is removed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "app.loan-service.mode=modern", "app.loan-service.fail-on-empty-modern=false", "app.migration.enabled=true",
        "app.migration.report-dir=target/migration-test/fixture-reports",
        "app.migration.audit-log=target/migration-test/migration-audit.log", "app.backup.dir=target/migration-test/backups"})
class ModernSeedFixtureIT extends IsolatedDatabaseTest {

    static final Path FIXTURE = Path.of("src/test/resources/golden/modern-seed-data.sql");

    @Autowired
    MigrationRunner runner;
    @Autowired
    DataSource modernDataSource;

    @Test
    void fixtureEqualsTheMigratedSeed() throws IOException {
        assertThat(runner.migrate()).as("--migrate on the seed data").isZero();
        List<String> actual = inserts(new JdbcTemplate(modernDataSource).queryForList(
                "SCRIPT SIMPLE NOSETTINGS TABLE MODERN.BORROWERS, MODERN.LOAN_PRODUCTS, MODERN.LOAN_ACCOUNTS, MODERN.PAYMENTS",
                String.class));
        Files.createDirectories(Path.of("target"));
        Files.write(Path.of("target/modern-seed-data.actual.sql"), actual);
        assertThat(actual).hasSize(25).containsExactlyElementsOf(inserts(Files.readAllLines(FIXTURE)));
    }

    private static List<String> inserts(List<String> lines) {
        return lines.stream().filter(l -> l.startsWith("INSERT INTO")).toList();
    }
}
