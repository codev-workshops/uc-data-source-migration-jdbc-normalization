package com.workshop.loanservice.migration.utility;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Section 7.6: planted rows. Each test asserts exactly the planted rejections or changes and no others. */
class MigrationEdgeCaseIT extends MigrationTestSupport {

    @Test
    void invalidValuesAreRejectedWithReasonsAndNothingIsCommitted() {
        legacyBorrower("B-90001", "PRI", "ACT", "02/30/2024");
        legacyBorrower("B-90002", "PRI", null, "01/01/1980");
        legacyLoan("LN-9001", "B-10001", "FXD30", "N/A", "ACT", "01/01/2020");
        legacyLoan("LN-9002", "B-10001", "FXD30", "1,487.025", "XXX", "");
        legacyLoan("LN-9003", "B-99999", "FXD30", "100,000", "ACT", "01/01/2020");
        legacyPayment("PMT-9001", "LN-9001", "01/01/2025", "10.00", "PST");

        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(runner.lastRun().status()).isEqualTo(MigrationRun.ROLLED_BACK);
        assertThat(count("borrowers")).isZero();
        assertThat(runner.lastRun().rejections()).extracting(r -> r.table() + ":" + r.legacyKey() + " " + r.change() + " " + r.reasons())
                .containsExactlyInAnyOrder(
                        "CDW_BORR_MSTR:B-90001 REJECTED [BORR_DOB_DT:INVALID_DATE]",
                        "CDW_BORR_MSTR:B-90002 REJECTED [BORR_STAT_CD:MISSING_REQUIRED]",
                        "CDW_LN_ACCT:LN-9001 REJECTED [LN_ORIG_AMT:INVALID_NUMBER]",
                        "CDW_LN_ACCT:LN-9002 REJECTED [LN_ORIG_AMT:TOO_MANY_DECIMALS, LN_ORIG_DT:MISSING_REQUIRED, LN_STAT_CD:UNKNOWN_CODE]",
                        "CDW_LN_ACCT:LN-9003 REJECTED [BORR_ID:ORPHAN_BORROWER]",
                        "CDW_PMT_HIST:PMT-9001 CHILD_OF_REJECTED [CDW_LN_ACCT:LN-9001 was rejected]");
        assertThat(checks()).containsEntry("I7", false);
        assertThat(changes("REJECTED")).hasSize(7);
    }

    @Test
    void paddedKeyIsItsOwnRecordAndKeptAsStored() {
        legacyBorrower(" B-10001", "PRI", "ACT", "01/01/1980");
        assertThat(runner.migrate()).isZero();
        assertThat(runner.lastRun().rejections()).isEmpty();
        assertThat(changes("KEPT_AS_STORED")).extracting(c -> c.column() + "=" + c.legacyValue())
                .containsExactly("BORR_ID= B-10001");
        assertThat(modern.queryForList("SELECT external_id FROM MODERN.borrowers WHERE TRIM(external_id) = 'B-10001'"
                + " ORDER BY id", String.class)).containsExactly("B-10001", " B-10001");
    }

    @Test
    void trimsAndBlanksAreMigratedAndLogged() {
        legacy.update("UPDATE LEGACY.CDW_BORR_MSTR SET BORR_ADDR_LN1 = '  1 Main St ', BORR_ZIP_CD = '  ',"
                + " BORR_CTY_NM = ' Springfield ', BORR_EMAIL_ADDR = '  ' WHERE BORR_ID = 'B-10001'");
        assertThat(runner.migrate()).isZero();
        assertThat(changes("TRIMMED")).extracting(Change::column).containsExactly("BORR_ADDR_LN1");
        assertThat(changes("BLANK_TO_NULL")).extracting(Change::column).containsExactly("BORR_ZIP_CD");
        assertThat(changes("KEPT_AS_STORED")).extracting(Change::column).containsExactly("BORR_CTY_NM", "BORR_EMAIL_ADDR");
        assertThat(modern.queryForMap("SELECT address_line1, zip_code, city, email FROM MODERN.borrowers WHERE external_id = 'B-10001'"))
                .containsEntry("ADDRESS_LINE1", "1 Main St").containsEntry("ZIP_CODE", null)
                .containsEntry("CITY", " Springfield ").containsEntry("EMAIL", "  ");
    }

    @Test
    void underivablePaymentIdsAreGeneratedAndLogged() {
        legacyPayment("PAY-ABC", "LN-2019-00142", "01/15/2026", "10.00", "PST");
        legacyPayment("PMT-012", "LN-2019-00142", "02/15/2026", "10.00", "PST");
        legacyPayment("PMT-12", "LN-2019-00142", "03/15/2026", "10.00", "PST");
        assertThat(runner.migrate()).isZero();
        assertThat(runner.lastRun().generatedPaymentIds()).containsExactly(
                java.util.Map.entry("PAY-ABC", PaymentIdAssigner.NOT_NUMERIC), java.util.Map.entry("PMT-12", PaymentIdAssigner.ID_TAKEN));
        assertThat(changes("ID_GENERATED")).extracting(Change::legacyKey, Change::storedValue).containsExactly(
                org.assertj.core.groups.Tuple.tuple("PAY-ABC", "2025120006"), org.assertj.core.groups.Tuple.tuple("PMT-12", "2025120007"));
        assertThat(runner.lastRun().identityRestarts()).containsEntry("payments", 2025120008L);
    }

    @Test
    void paymentsInDifferentYearsAreStoredWithRealDates() {
        legacyPayment("PMT-2026010001", "LN-2019-00142", "01/15/2026", "1,487.02", "PST");
        assertThat(runner.migrate()).isZero();
        assertThat(modern.queryForList("SELECT payment_id FROM MODERN.payments p JOIN MODERN.loan_accounts l ON l.id = p.loan_account_id"
                + " WHERE l.account_number = 'LN-2019-00142' ORDER BY payment_date DESC", String.class))
                .containsExactly("PMT-2026010001", "PMT-2025120001", "PMT-2025110001");
    }

    @Test
    void kl9StopChecksFailTheRun() {
        legacy.update("UPDATE LEGACY.CDW_BORR_MSTR SET BORR_REC_TYP = 'COB' WHERE BORR_ID = 'B-10002'");
        legacy.update("UPDATE LEGACY.CDW_LN_ACCT SET BORR_LST_NM = 'Smith' WHERE LN_ACCT_NBR = 'LN-2019-00142'");
        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(checks()).containsEntry("KL9-REC-TYPE", false).containsEntry("D4-COPIED-NAMES", false);
        assertThat(count("borrowers")).isZero();
    }

    @Test
    void approvedNonOperationalRejectionPassesButOperationalNeverDoes() throws Exception {
        legacyLoan("LN-9010", "B-10001", "FXD30", "N/A", "CLO", "01/01/2020");
        legacyLoan("LN-9011", "B-10001", "FXD30", "N/A", "ACT", "01/01/2020");
        Path approvals = Files.createTempFile("approved", ".csv");
        Files.writeString(approvals, "table,legacy_key,category,approver\nCDW_LN_ACCT,LN-9010,OBSOLETE,Data Owner\n"
                + "CDW_LN_ACCT,LN-9011,OBSOLETE,Data Owner\n");
        settings.setApprovedRejections(approvals);
        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(runner.lastRun().checks().stream().filter(c -> c.id().equals("I7")).findFirst().orElseThrow().failures())
                .containsExactly("CDW_LN_ACCT:LN-9011 REJECTED [LN_ORIG_AMT:INVALID_NUMBER] is an operational record");

        legacy.update("DELETE FROM LEGACY.CDW_LN_ACCT WHERE LN_ACCT_NBR = 'LN-9011'");
        assertThat(runner.migrate()).isZero();
        assertThat(count("loan_accounts")).isEqualTo(5);
    }

    @Test
    void tamperedModernDataFailsTheRightChecks() {
        assertThat(runner.migrate()).isZero();
        modern.update("UPDATE MODERN.payments SET total_amount = 1487.03 WHERE payment_id = 'PMT-2025120001'");
        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(runner.lastRun().checks().stream().filter(c -> !c.passed()).map(CheckResult::id)).contains("I2", "I6");
        assertThat(runner.lastRun().checks().stream().filter(c -> c.id().equals("I6")).findFirst().orElseThrow().failures())
                .anyMatch(f -> f.contains("PMT-2025120001.total_amount"));
    }

    @Test
    void unwritableChangeLogOrBackupFailsWithoutWriting() throws Exception {
        Path blocker = Files.createTempFile("not-a-dir", ".tmp");
        settings.getBackup().setDir(blocker);
        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(runner.lastRun().errors()).anyMatch(e -> e.startsWith("BACKUP_FAILED"));
        assertThat(count("borrowers")).isZero();

        settings.getBackup().setDir(Path.of("target/migration-test/backups"));
        settings.setReportDir(blocker);
        assertThat(runner.migrate()).isEqualTo(1);
        assertThat(count("borrowers")).isZero();
    }
}
