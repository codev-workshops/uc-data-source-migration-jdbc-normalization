package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@SpringBootTest(properties = "app.migration.spot-check-sample-size=2")
@ActiveProfiles("test")
class MigrationOperationalIntegrationTest {

    @Autowired MigrationService migrationService;
    @Autowired @Qualifier("modernDataSource") DataSource modernDataSource;

    @Test
    void sampledSpotCheckPassesButIsNotAFullMatch() {
        ReconciliationReport report = migrationService.migrate().reconciliation();

        assertThat(report.passed()).isTrue();
        assertThat(report.fullMatch()).isFalse();
        assertThat(report.checks()).filteredOn(c -> c.checkName().equals(ReconciliationService.OVERALL))
                .singleElement().satisfies(c -> assertThat(c.details()).contains("sampled(2 per table)"));
    }

    @Test
    void modernSchemaScriptCanRerunOnAnInitializedDatabase() {
        assertThatCode(() -> new ResourceDatabasePopulator(new ClassPathResource("schema-modern.sql"))
                .execute(modernDataSource)).doesNotThrowAnyException();
    }
}
