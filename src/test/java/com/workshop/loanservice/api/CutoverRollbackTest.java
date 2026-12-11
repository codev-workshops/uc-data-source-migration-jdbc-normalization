package com.workshop.loanservice.api;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.config.DataSourceMode;
import com.workshop.loanservice.golden.GoldenFiles;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.modern.MigrationReportRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cutover profile serves modern data after a passing reconciliation; flipping the flag back to legacy is instant. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "cutover"})
class CutoverRollbackTest {

    @Autowired MockMvc mvc;
    @Autowired AppProperties properties;
    @Autowired LoanService loanService;
    @Autowired MigrationReportRepository migrationReport;
    @Autowired LegacyBorrowerRepository legacyBorrowers;
    @Autowired LegacyLoanProductRepository legacyProducts;
    @Autowired LegacyLoanAccountRepository legacyAccounts;
    @Autowired LegacyPaymentRepository legacyPayments;

    @AfterEach
    void restoreMode() {
        properties.getDatasource().setMode(DataSourceMode.MODERN);
    }

    @Test
    void cutoverServesModernAfterPassingReconciliation() throws Exception {
        assertThat(loanService.mode()).isEqualTo(DataSourceMode.MODERN);
        assertThat(migrationReport.findAll()).isNotEmpty().allMatch(e -> e.isPassed());
        assertAllEndpointsMatchGolden(false);
    }

    @Test
    void rollbackByFlagFlipServesLegacyWithoutDataMovement() throws Exception {
        properties.getDatasource().setMode(DataSourceMode.LEGACY);

        assertThat(loanService.mode()).isEqualTo(DataSourceMode.LEGACY);
        assertAllEndpointsMatchGolden(true);
        assertThat(legacyBorrowers.count()).isEqualTo(5);
        assertThat(legacyProducts.count()).isEqualTo(5);
        assertThat(legacyAccounts.count()).isEqualTo(5);
        assertThat(legacyPayments.count()).isEqualTo(10);

        properties.getDatasource().setMode(DataSourceMode.MODERN);
        assertAllEndpointsMatchGolden(false);
    }

    private void assertAllEndpointsMatchGolden(boolean exactScale) throws Exception {
        for (Map.Entry<String, String> golden : GoldenFiles.endpoints().entrySet()) {
            String body = mvc.perform(get(golden.getValue())).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            GoldenFiles.assertMatches(golden.getKey(), body, exactScale);
        }
    }
}
