package com.workshop.loanservice.migration.regression;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.service.LoanOperations;
import com.workshop.loanservice.migration.utility.MigrationRunner;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** ID2 on a year boundary: legacy sorts the date text wrongly, modern sorts the real date. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "app.loan-service.mode=modern", "app.loan-service.fail-on-empty-modern=false", "app.migration.enabled=true",
        "app.migration.report-dir=target/migration-test/reports",
        "app.migration.audit-log=target/migration-test/migration-audit.log", "app.backup.dir=target/migration-test/backups"})
class ModernPaymentOrderIT extends IsolatedDatabaseTest {

    @Autowired
    LoanOperations modern;
    @Autowired
    com.workshop.loanservice.legacy.service.LoanService legacy;
    @Autowired
    MigrationRunner runner;
    @Autowired
    @Qualifier("legacyDataSource")
    DataSource legacyDataSource;

    @Test
    void newestPaymentFirstAcrossYears() {
        new JdbcTemplate(legacyDataSource).update("INSERT INTO LEGACY.CDW_PMT_HIST VALUES ('PMT-2026010001',"
                + " 'LN-2019-00142', '01/15/2026', '1,487.02', '1,012.50', '474.52', '0.00', '0.00', 'REG', 'PST',"
                + " '01/15/2026', '01/15/2026', '01/15/2026', '01/15/2026')");
        assertThat(runner.migrate()).isZero();

        assertThat(legacy.getPaymentsByLoan("LN-2019-00142")).extracting(PaymentDto::getPaymentId)
                .containsExactly("PMT-2025120001", "PMT-2025110001", "PMT-2026010001");
        assertThat(modern.getPaymentsByLoan("LN-2019-00142")).extracting(PaymentDto::getPaymentId)
                .containsExactly("PMT-2026010001", "PMT-2025120001", "PMT-2025110001");
    }
}
