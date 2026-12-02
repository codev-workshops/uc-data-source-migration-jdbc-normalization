package com.workshop.loanservice.migration.utility;

import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The utility in-process on an isolated in-memory database; LEGACY is reset to the seed before every test. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "app.migration.enabled=true",
        "app.migration.report-dir=target/migration-test/reports",
        "app.migration.audit-log=target/migration-test/migration-audit.log",
        "app.backup.dir=target/migration-test/backups"})
abstract class MigrationTestSupport extends IsolatedDatabaseTest {

    @Autowired
    MigrationRunner runner;
    @Autowired
    MigrationSettings settings;
    @Autowired
    @Qualifier("legacyDataSource")
    DataSource legacyDataSource;
    @Autowired
    @Qualifier("dataSource")
    DataSource modernDataSource;

    JdbcTemplate legacy;
    JdbcTemplate modern;
    private Path reportDir;
    private Path backupDir;

    @BeforeEach
    void resetDatabases() {
        legacy = new JdbcTemplate(legacyDataSource);
        modern = new JdbcTemplate(modernDataSource);
        reportDir = settings.getReportDir();
        backupDir = settings.getBackup().getDir();
        settings.setApprovedRejections(null);
        List.of("payments", "loan_accounts", "loan_products", "borrowers").forEach(t -> modern.update("DELETE FROM MODERN." + t));
        List.of("CDW_PMT_HIST", "CDW_LN_ACCT", "CDW_LN_PROD", "CDW_BORR_MSTR").forEach(t -> legacy.update("DELETE FROM LEGACY." + t));
        new ResourceDatabasePopulator(new ClassPathResource("data-legacy.sql")).execute(legacyDataSource);
    }

    @org.junit.jupiter.api.AfterEach
    void restoreSettings() {
        settings.setReportDir(reportDir);
        settings.getBackup().setDir(backupDir);
    }

    long count(String table) {
        return modern.queryForObject("SELECT COUNT(*) FROM MODERN." + table, Long.class);
    }

    List<Change> changes(String type) {
        return runner.lastRun().changes().stream().filter(c -> c.change().equals(type)).toList();
    }

    Map<String, Boolean> checks() {
        Map<String, Boolean> result = new LinkedHashMap<>();
        runner.lastRun().checks().forEach(c -> result.put(c.id(), c.passed()));
        return result;
    }

    void legacyBorrower(String id, String recordType, String statusCode, String dob) {
        legacy.update("INSERT INTO LEGACY.CDW_BORR_MSTR VALUES (?, 'Anna', 'Test', NULL, 'ENC_T', ?, '1 Main St', NULL, 'Town',"
                + " 'IL', '60000', '312-555-0000', 'a@t.com', '700', 'EMPLOYED', '50,000', '01/01/2020', '01/02/2020', ?, ?)",
                id, dob, statusCode, recordType);
    }

    void legacyLoan(String number, String borrower, String product, String originalAmount, String status, String origination) {
        List<Map<String, Object>> master = legacy.queryForList(
                "SELECT BORR_FST_NM, BORR_LST_NM FROM LEGACY.CDW_BORR_MSTR WHERE BORR_ID = ?", borrower);
        Object first = master.isEmpty() ? "Anna" : master.get(0).get("BORR_FST_NM");
        Object last = master.isEmpty() ? "Test" : master.get(0).get("BORR_LST_NM");
        legacy.update("INSERT INTO LEGACY.CDW_LN_ACCT VALUES (?, ?, ?, ?, '0000', ?, ?, '90,000.00', '4.000', '360',"
                + " '500.00', ?, '01/01/2050', '02/01/2020', '01/01/2026', ?, '0', '100.00', '80.0', '1 Main St', 'Town', 'IL',"
                + " '60000', 'SFR', '120,000', '01/01/2020', '12/01/2025')",
                number, borrower, first, last, product, originalAmount, origination, status);
    }

    void legacyPayment(String id, String loan, String date, String total, String status) {
        legacy.update("INSERT INTO LEGACY.CDW_PMT_HIST VALUES (?, ?, ?, ?, ?, '0.00', '0.00', '0.00', 'REG', ?, ?, ?, ?, ?)",
                id, loan, date, total, total, status, date, date, date, date);
    }

    String file(String name) throws Exception {
        return Files.readString(runner.lastRun().reportDir().resolve(name));
    }
}
