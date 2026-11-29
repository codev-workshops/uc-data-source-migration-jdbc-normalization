package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "loan.migration.run-on-startup=false")
@ActiveProfiles("test")
@DirtiesContext
class MigrationLockTest {

    @Autowired
    private LegacyToModernMigrator migrator;

    @Autowired
    private DataSource modernDataSource;

    @Autowired
    @Qualifier("modernJdbcTemplate")
    private JdbcTemplate modern;

    @Test
    void refusesToRunWhileAnotherInstanceHoldsTheLockAndRunsOnceItIsReleased() throws Exception {
        try (Connection otherInstance = modernDataSource.getConnection()) {
            otherInstance.setAutoCommit(false);
            try (Statement statement = otherInstance.createStatement()) {
                statement.executeQuery("SELECT name FROM migration_lock WHERE name = '"
                        + LegacyToModernMigrator.LOCK_NAME + "' FOR UPDATE").close();
            }

            assertThatThrownBy(migrator::migrate)
                    .isInstanceOf(MigrationLockedException.class)
                    .hasMessageContaining("Another instance holds the migration lock");
            assertThat(modern.queryForObject("SELECT COUNT(*) FROM borrowers", Integer.class)).isZero();

            otherInstance.rollback();
        }

        MigrationReport report = migrator.migrate();

        assertThat(report.get("borrowers").getInserted()).isEqualTo(5);
        assertThat(report.get("payments").getInserted()).isEqualTo(10);
        assertThat(modern.queryForObject("SELECT locked_by FROM migration_lock", String.class)).isNotBlank();
    }
}
