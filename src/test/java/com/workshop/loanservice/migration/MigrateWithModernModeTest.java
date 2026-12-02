package com.workshop.loanservice.migration;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** The empty-modern startup check must not stop {@code --migrate} itself. */
class MigrateWithModernModeTest {

    @Test
    void migrateStillRunsWhenModeIsModernAndModernIsEmpty() {
        String name = "migrate-" + UUID.randomUUID();
        String[] args = {"--migrate",
                "--app.loan-service.mode=modern",
                "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY"),
                "--app.migration.report-dir=target/migration-test/reports",
                "--app.migration.audit-log=target/migration-test/migration-audit.log",
                "--app.backup.dir=target/migration-test/backups"};
        assertThat(LoanServiceApplication.runMigration(args)).isZero();
    }

    @Test
    void restoreRepairsAMissingModernTableWhenModeIsModern() throws Exception {
        String name = "restore-" + UUID.randomUUID();
        String backups = "target/migration-test/backups-" + name;
        String[] common = {"--app.loan-service.mode=modern",
                "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY"),
                "--app.migration.report-dir=target/migration-test/reports",
                "--app.migration.audit-log=target/migration-test/migration-audit.log",
                "--app.backup.dir=" + backups};
        assertThat(LoanServiceApplication.runMigration(with(common, "--migrate"))).isZero();
        Path backup;
        try (Stream<Path> dirs = Files.list(Path.of(backups))) {
            backup = dirs.filter(Files::isDirectory).findFirst().orElseThrow();
        }
        String url = IsolatedDatabaseTest.url(name, "MODERN");
        try (Connection c = DriverManager.getConnection(url, "sa", "")) {
            c.createStatement().execute("DROP TABLE MODERN.PAYMENTS");
        }
        assertThat(LoanServiceApplication.runMigration(with(common, "--migrate", "--app.backup.restore-from=" + backup)))
                .isZero();
        assertThat(payments(url)).as("the backup is taken before --migrate writes").isZero();
        assertThat(LoanServiceApplication.runMigration(with(common, "--migrate"))).isZero();
        assertThat(payments(url)).isEqualTo(10);
    }

    private static int payments(String url) throws Exception {
        try (Connection c = DriverManager.getConnection(url, "sa", "");
             ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM MODERN.PAYMENTS")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void onlyARestoreSkipsSchemaValidationAndAnOperatorChoiceIsNotRepeated() {
        String skip = "--app.datasource.modern.ddl-auto=none";
        assertThat(LoanServiceApplication.withMigrationEnabled(new String[] {"--migrate"})).doesNotContain(skip);
        assertThat(LoanServiceApplication.withMigrationEnabled(new String[] {"--migrate", "--app.backup.restore-from=b"}))
                .containsOnlyOnce(skip);
        assertThat(LoanServiceApplication.withMigrationEnabled(
                new String[] {"--migrate", "--app.backup.restore-from=b", "--app.datasource.modern.ddl-auto=validate"}))
                .doesNotContain(skip);
    }

    private static String[] with(String[] common, String... extra) {
        return Stream.concat(Stream.of(extra), Stream.of(common)).toArray(String[]::new);
    }
}
