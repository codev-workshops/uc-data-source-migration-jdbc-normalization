package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.modern.MigrationError;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.modern.MigrationErrorRepository;
import com.workshop.loanservice.repository.modern.MigrationReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/** Dirty legacy data is quarantined (never dropped) and reconciliation detects tampered modern data. */
@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MigrationDataQualityIntegrationTest {

    @Autowired MigrationService migrationService;
    @Autowired ReconciliationService reconciliationService;
    @Autowired LegacyBorrowerRepository legacyBorrowers;
    @Autowired LegacyLoanProductRepository legacyProducts;
    @Autowired LegacyLoanAccountRepository legacyAccounts;
    @Autowired LegacyPaymentRepository legacyPayments;
    @Autowired MigrationErrorRepository migrationErrors;
    @Autowired MigrationReportRepository migrationReport;
    @Autowired @Qualifier("modernJdbcTemplate") JdbcTemplate modernJdbc;

    @Test
    void quarantinesMalformedDuplicateAndOrphanRowsAndReconcilesTheRest() {
        LegacyBorrower duplicate = copy(legacyBorrowers.findById("B-10001").orElseThrow(), new LegacyBorrower());
        duplicate.setBorrowerId(" B-10001");
        LegacyBorrower malformed = copy(legacyBorrowers.findById("B-10002").orElseThrow(), new LegacyBorrower());
        malformed.setBorrowerId("B-20001");
        malformed.setDateOfBirth("1985-13-45");
        malformed.setCreditScore("abc");
        legacyBorrowers.saveAll(List.of(duplicate, malformed));

        LegacyLoanProduct blankName = copy(legacyProducts.findAll().get(0), new LegacyLoanProduct());
        blankName.setProductCode("BAD-PROD");
        blankName.setDescription(" ");
        legacyProducts.save(blankName);

        LegacyLoanAccount badAmount = copy(legacyAccounts.findById("LN-2019-00142").orElseThrow(), new LegacyLoanAccount());
        badAmount.setLoanAccountNumber("LN-BAD-0001");
        badAmount.setOriginalAmount("12,34.00");
        LegacyLoanAccount orphan = copy(legacyAccounts.findById("LN-2020-00398").orElseThrow(), new LegacyLoanAccount());
        orphan.setLoanAccountNumber("LN-ORPHAN-01");
        orphan.setBorrowerId("B-99999");
        legacyAccounts.saveAll(List.of(badAmount, orphan));

        LegacyPayment badDate = copy(legacyPayments.findById("PMT-2025120001").orElseThrow(), new LegacyPayment());
        badDate.setPaymentSequenceNumber("PMT-BAD-0001");
        badDate.setPaymentDate("2025-12-15");
        LegacyPayment ofQuarantinedLoan = copy(legacyPayments.findById("PMT-2025120001").orElseThrow(), new LegacyPayment());
        ofQuarantinedLoan.setPaymentSequenceNumber("PMT-ORPH-0001");
        ofQuarantinedLoan.setLoanAccountNumber("LN-BAD-0001");
        legacyPayments.saveAll(List.of(badDate, ofQuarantinedLoan));

        MigrationResult result = migrationService.migrate();

        assertThat(result.entities()).extracting(EntityCounts::targetTable, EntityCounts::legacyRows,
                        EntityCounts::migrated, EntityCounts::quarantined)
                .containsExactly(tuple("borrowers", 7, 5, 2), tuple("loan_products", 6, 5, 1),
                        tuple("loan_accounts", 7, 5, 2), tuple("payments", 12, 10, 2));
        assertThat(result.reconciliation().passed()).isTrue();
        assertThat(result.reconciliation().fullMatch()).isFalse();
        assertThat(result.reconciliation().quarantinedRows()).isEqualTo(7);

        List<MigrationError> errors = migrationErrors.findByRunIdOrderByIdAsc(result.runId());
        assertThat(errors).extracting(MigrationError::getSourceKey, MigrationError::getFieldName,
                        MigrationError::getRawValue)
                .contains(tuple("B-10001", "key", " B-10001"),
                        tuple("B-20001", "BORR_DOB_DT", "1985-13-45"),
                        tuple("B-20001", "BORR_CRDT_SCR", "abc"),
                        tuple("BAD-PROD", "PROD_DESC_TXT", " "),
                        tuple("LN-BAD-0001", "LN_ORIG_AMT", "12,34.00"),
                        tuple("LN-ORPHAN-01", "BORR_ID", "B-99999"),
                        tuple("PMT-BAD-0001", "PMT_DT", "2025-12-15"),
                        tuple("PMT-ORPH-0001", "LN_ACCT_NBR", "LN-BAD-0001"));
    }

    @Test
    void reconciliationFailsWhenModernDataDiverges() {
        MigrationResult clean = migrationService.migrate();
        assertThat(clean.reconciliation().fullMatch()).isTrue();

        modernJdbc.update("UPDATE payments SET total_amount = total_amount + 1 WHERE external_ref = 'PMT-2025120001'");
        modernJdbc.update("UPDATE borrowers SET email = 'changed@example.com' WHERE external_id = 'B-10001'");
        modernJdbc.update("DELETE FROM payment_status_history WHERE payment_id = "
                + "(SELECT id FROM payments WHERE external_ref = 'PMT-2025120002')");
        modernJdbc.update("DELETE FROM payments WHERE external_ref = 'PMT-2025120002'");
        modernJdbc.update("DELETE FROM loan_account_status_history WHERE loan_account_id = "
                + "(SELECT id FROM loan_accounts WHERE account_number = 'LN-2019-00142')");

        ReconciliationReport report = reconciliationService.reconcile("tampered-run");

        assertThat(report.passed()).isFalse();
        assertThat(report.checks()).filteredOn(c -> !c.passed())
                .extracting(ReconciliationCheck::checkName, ReconciliationCheck::entityName)
                .contains(tuple(ReconciliationService.ROW_COUNT, "payments"),
                        tuple(ReconciliationService.AMOUNT_SUM, "payments.total_amount"),
                        tuple(ReconciliationService.SPOT_CHECK, "payments"),
                        tuple(ReconciliationService.SPOT_CHECK, "borrowers"),
                        tuple(ReconciliationService.AUDIT_COVERAGE, "loan_account_status_history"),
                        tuple(ReconciliationService.OVERALL, "all"));
        assertThat(report.checks()).filteredOn(c -> c.entityName().equals("borrowers")
                        && c.checkName().equals(ReconciliationService.SPOT_CHECK))
                .singleElement().satisfies(c -> assertThat(c.details()).contains("B-10001.BORR_EMAIL_ADDR"));
        assertThat(migrationReport.findAll()).anyMatch(e -> "tampered-run".equals(e.getRunId()) && !e.isPassed());
    }

    private static <T> T copy(T source, T target) {
        BeanUtils.copyProperties(source, target);
        return target;
    }
}
