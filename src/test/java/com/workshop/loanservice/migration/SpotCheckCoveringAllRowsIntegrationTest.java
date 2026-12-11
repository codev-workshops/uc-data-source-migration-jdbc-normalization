package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.migration.spot-check-sample-size=100")
@ActiveProfiles("test")
class SpotCheckCoveringAllRowsIntegrationTest {

    @Autowired MigrationService migrationService;

    @Test
    void sampleLimitAboveEveryTableSizeIsAFullMatch() {
        ReconciliationReport report = migrationService.migrate().reconciliation();

        assertThat(report.fullMatch()).isTrue();
        assertThat(report.checks()).filteredOn(c -> c.checkName().equals(ReconciliationService.OVERALL))
                .singleElement().satisfies(c -> assertThat(c.details()).contains("spotCheck=all rows"));
    }
}
