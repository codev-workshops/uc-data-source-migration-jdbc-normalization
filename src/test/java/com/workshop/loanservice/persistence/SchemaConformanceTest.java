package com.workshop.loanservice.persistence;

import com.workshop.loanservice.support.GitInfo;
import com.workshop.loanservice.support.Hashing;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway V1 equals {@code data/modern-schema/modern_tables.sql}, and differs from the original
 * specification on {@code main} only by the approved DV1 and DV5 changes (proposal section 3.5).
 */
@SpringBootTest(properties = "app.datasource.modern.ddl-auto=validate")
class SchemaConformanceTest extends IsolatedDatabaseTest {

    static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");
    static final Path V1 = MIGRATIONS.resolve("V1__create_modern_tables.sql");
    static final String SPEC = "data/modern-schema/modern_tables.sql";
    static final Path CHECKSUMS = Path.of("src", "test", "resources", "golden", "flyway-migrations.sha256");

    /** Each approved change, as written in V1. */
    static final List<String> APPROVED_CHANGES = List.of(
            "payment_id VARCHAR(20) UNIQUE NOT NULL, ",
            ", CONSTRAINT ck_borrowers_status CHECK (status IN ('ACTIVE', 'INACTIVE'))",
            ", CONSTRAINT ck_loan_products_rate_type CHECK (rate_type IN ('FIXED', 'VARIABLE'))",
            ", CONSTRAINT ck_loan_accounts_status CHECK (status IN ('ACTIVE', 'CLOSED', 'DEFAULT', 'FORBEARANCE'))",
            ", CONSTRAINT ck_payments_type CHECK (type IN ('REGULAR', 'EXTRA', 'PARTIAL', 'PREPAYMENT'))",
            ", CONSTRAINT ck_payments_status CHECK (status IN ('POSTED', 'REVERSED', 'NSF', 'PENDING'))");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Flyway flyway;

    JdbcTemplate legacyJdbc;

    @Autowired
    void legacyJdbc(@Qualifier("legacyDataSource") DataSource legacyDataSource) {
        this.legacyJdbc = new JdbcTemplate(legacyDataSource);
    }

    @Test
    void flywayV1EqualsTheSpecificationFile() throws IOException {
        assertThat(normalize(Files.readString(V1))).isEqualTo(normalize(Files.readString(Path.of(SPEC))));
    }

    @Test
    void onlyApprovedChangesFromTheOriginalSpecification() throws IOException {
        String v1 = normalize(Files.readString(V1));
        for (String change : APPROVED_CHANGES) {
            assertThat(v1.split(java.util.regex.Pattern.quote(change), -1)).as(change).hasSize(2);
            v1 = v1.replace(change, "");
        }
        String original = normalize(new String(GitInfo.showFile("origin/main", SPEC), StandardCharsets.UTF_8));
        assertThat(v1).isEqualTo(original);
    }

    @Test
    void appliedMigrationsAreUnchanged() throws IOException {
        Map<String, String> expected = new LinkedHashMap<>();
        for (String line : Files.readAllLines(CHECKSUMS)) {
            if (!line.isBlank() && !line.startsWith("#")) {
                String[] parts = line.split("\\s+", 2);
                expected.put(parts[1], parts[0]);
            }
        }
        Map<String, String> actual = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            for (Path file : files.sorted().toList()) {
                actual.put(file.getFileName().toString(), Hashing.sha256(Files.readAllBytes(file)));
            }
        }
        assertThat(actual).isEqualTo(expected);

        MigrationInfo[] applied = flyway.info().applied();
        assertThat(applied).hasSize(1);
        assertThat(applied[0].getVersion().getVersion()).isEqualTo("1");
        assertThat(applied[0].getState()).isEqualTo(MigrationState.SUCCESS);
    }

    @Test
    void modernSchemaHasTheSpecifiedTablesKeysAndIndexes() {
        assertThat(jdbc.queryForList("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES"
                + " WHERE TABLE_SCHEMA = 'MODERN' AND TABLE_TYPE = 'BASE TABLE'", String.class))
                .containsExactlyInAnyOrder("BORROWERS", "LOAN_PRODUCTS", "LOAN_ACCOUNTS", "PAYMENTS", "flyway_schema_history");
        assertThat(constraints("FOREIGN KEY")).hasSize(3);
        assertThat(constraints("CHECK")).containsExactlyInAnyOrder("CK_BORROWERS_STATUS", "CK_LOAN_PRODUCTS_RATE_TYPE",
                "CK_LOAN_ACCOUNTS_STATUS", "CK_PAYMENTS_TYPE", "CK_PAYMENTS_STATUS");
        assertThat(jdbc.queryForList("SELECT INDEX_NAME FROM INFORMATION_SCHEMA.INDEXES WHERE INDEX_SCHEMA = 'MODERN'", String.class))
                .contains("IDX_BORROWERS_EMAIL", "IDX_BORROWERS_STATUS", "IDX_LOAN_ACCOUNTS_BORROWER",
                        "IDX_LOAN_ACCOUNTS_STATUS", "IDX_PAYMENTS_LOAN", "IDX_PAYMENTS_DATE");
        assertThat(jdbc.queryForMap("SELECT IS_NULLABLE, CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS"
                + " WHERE TABLE_SCHEMA = 'MODERN' AND TABLE_NAME = 'PAYMENTS' AND COLUMN_NAME = 'PAYMENT_ID'"))
                .containsEntry("IS_NULLABLE", "NO").containsEntry("CHARACTER_MAXIMUM_LENGTH", 20L);
    }

    @Test
    void flywayNeverTouchesTheLegacySchema() {
        assertThat(legacyJdbc.queryForList("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'LEGACY'",
                String.class)).containsExactlyInAnyOrder("CDW_BORR_MSTR", "CDW_LN_PROD", "CDW_LN_ACCT", "CDW_PMT_HIST");
    }

    private List<String> constraints(String type) {
        return jdbc.queryForList("SELECT CONSTRAINT_NAME FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS"
                + " WHERE TABLE_SCHEMA = 'MODERN' AND CONSTRAINT_TYPE = ?", String.class, type);
    }

    static String normalize(String sql) {
        return sql.replaceAll("--[^\\n]*", " ").replaceAll("\\s+", " ").trim();
    }
}
