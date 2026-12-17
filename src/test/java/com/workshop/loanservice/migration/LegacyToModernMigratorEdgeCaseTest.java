package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the migrator against seed data plus malformed legacy rows (startup migration disabled).
 */
@SpringBootTest(properties = "app.migration.run-on-startup=false")
class LegacyToModernMigratorEdgeCaseTest {

    @Autowired private LegacyToModernMigrator migrator;
    @Autowired private BorrowerRepository borrowerRepository;
    @Autowired private LoanAccountRepository loanAccountRepository;
    @Autowired @Qualifier("legacyDataSource") private DataSource legacyDataSource;

    @Test
    void malformedRowsAreReportedAndSkippedAndRerunIsIdempotent() {
        JdbcTemplate legacy = new JdbcTemplate(legacyDataSource);
        // Invalid date of birth
        legacy.update("INSERT INTO CDW_BORR_MSTR VALUES ('B-90001', 'Bad', 'Date', NULL, NULL, '13/45/1980', NULL, NULL, NULL, NULL, NULL, NULL, NULL, '700', NULL, '50,000', '01/01/2020', '01/01/2020', 'ACT', 'PRI')");
        // Valid row with blank optional values
        legacy.update("INSERT INTO CDW_BORR_MSTR VALUES ('B-90002', 'Null', 'Fields', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '', NULL, NULL, NULL, NULL, 'INA', 'PRI')");
        // Loan pointing at a borrower that does not exist
        legacy.update("INSERT INTO CDW_LN_ACCT VALUES ('LN-ORPHAN', 'B-99999', 'Ghost', 'User', '0000', 'FXD30', '100,000', '90,000.00', '4.000', '360', '477.42', '01/01/2020', '01/01/2050', '02/01/2020', '01/01/2026', 'ACT', '0', '0.00', '80.0', '1 Nowhere', 'Nowhere', 'NV', '00000', 'SFR', '125,000', '01/01/2020', '01/01/2020')");
        // Payment with a non-numeric amount
        legacy.update("INSERT INTO CDW_PMT_HIST VALUES ('PMT-BAD-AMT', 'LN-2019-00142', '10/15/2025', 'abc', '0.00', '0.00', '0.00', '0.00', 'REG', 'PST', NULL, NULL, NULL, NULL)");
        // Payment with an unknown status code
        legacy.update("INSERT INTO CDW_PMT_HIST VALUES ('PMT-BAD-STAT', 'LN-2019-00142', '10/15/2025', '1,487.02', '0.00', '0.00', '0.00', '0.00', 'REG', 'XYZ', NULL, NULL, NULL, NULL)");

        // Valid borrower and loan whose keys carry padding
        legacy.update("INSERT INTO CDW_BORR_MSTR VALUES (' B-90003 ', 'Padded', 'Key', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'ACT', 'PRI')");
        legacy.update("INSERT INTO CDW_LN_ACCT VALUES ('LN-PADDED', 'B-90003 ', 'Padded', 'Key', '0000', ' FXD30', '100,000', '90,000.00', '4.000', '360', '477.42', '01/01/2020', '01/01/2050', '02/01/2020', '01/01/2026', 'ACT', '0', '0.00', '80.0', '1 Somewhere', 'Somewhere', 'NV', '00000', 'SFR', '125,000', '01/01/2020', '01/01/2020')");
        // Rate with more decimal places than DECIMAL(5,3)
        legacy.update("INSERT INTO CDW_LN_ACCT VALUES ('LN-BAD-RATE', 'B-10001', 'Bad', 'Rate', '0000', 'FXD30', '100,000', '90,000.00', '4.1255', '360', '477.42', '01/01/2020', '01/01/2050', '02/01/2020', '01/01/2026', 'ACT', '0', '0.00', '80.0', '1 Nowhere', 'Nowhere', 'NV', '00000', 'SFR', '125,000', '01/01/2020', '01/01/2020')");
        // Payment amount too large for DECIMAL(10,2)
        legacy.update("INSERT INTO CDW_PMT_HIST VALUES ('PMT-TOO-BIG', 'LN-2019-00142', '10/15/2025', '123,456,789.00', '0.00', '0.00', '0.00', '0.00', 'REG', 'PST', NULL, NULL, NULL, NULL)");

        MigrationReport first = migrator.migrate();

        assertThat(first.isValid()).isFalse();
        assertCounts(first.getTable("borrowers"), 8, 7, 0, 1);
        assertCounts(first.getTable("loan_products"), 5, 5, 0, 0);
        assertCounts(first.getTable("loan_accounts"), 8, 6, 0, 2);
        assertCounts(first.getTable("payments"), 13, 10, 0, 3);
        assertThat(first.getTable("borrowers").getFailures()).singleElement().asString()
                .contains("B-90001", "BORR_DOB_DT");
        assertThat(first.getTable("loan_accounts").getFailures())
                .anySatisfy(f -> assertThat(f).contains("LN-ORPHAN", "B-99999"))
                .anySatisfy(f -> assertThat(f).contains("LN-BAD-RATE", "LN_INT_RT"));
        assertThat(first.getTable("payments").getFailures())
                .anySatisfy(f -> assertThat(f).contains("PMT-TOO-BIG", "PMT_AMT"))
                .anySatisfy(f -> assertThat(f).contains("PMT-BAD-AMT", "PMT_AMT"))
                .anySatisfy(f -> assertThat(f).contains("PMT-BAD-STAT", "XYZ"));
        assertThat(first.getDiscrepancies())
                .anySatisfy(d -> assertThat(d).contains("borrowers row count: legacy=8 modern=7"))
                .anySatisfy(d -> assertThat(d).contains("loan_accounts.original_amount"))
                .anySatisfy(d -> assertThat(d).contains("payments.total_amount"));

        Borrower sparse = borrowerRepository.findByExternalId("B-90002").orElseThrow();
        assertThat(sparse.getCreditScore()).isNull();
        assertThat(sparse.getAnnualIncome()).isNull();
        assertThat(sparse.getDateOfBirth()).isNull();

        assertThat(loanAccountRepository.findByBorrowerExternalIdOrderByIdAsc("B-90003"))
                .extracting(a -> a.getAccountNumber()).containsExactly("LN-PADDED");

        MigrationReport rerun = migrator.migrate();

        assertCounts(rerun.getTable("borrowers"), 8, 0, 7, 1);
        assertCounts(rerun.getTable("loan_products"), 5, 0, 5, 0);
        assertCounts(rerun.getTable("loan_accounts"), 8, 0, 6, 2);
        assertCounts(rerun.getTable("payments"), 13, 0, 10, 3);
    }

    private static void assertCounts(MigrationReport.TableResult result,
                                     int legacy, int migrated, int duplicates, int failed) {
        assertThat(result.getLegacyRows()).as(result.getTable() + " legacy").isEqualTo(legacy);
        assertThat(result.getMigrated()).as(result.getTable() + " migrated").isEqualTo(migrated);
        assertThat(result.getSkippedDuplicates()).as(result.getTable() + " duplicates").isEqualTo(duplicates);
        assertThat(result.getFailures()).as(result.getTable() + " failures").hasSize(failed);
    }
}
