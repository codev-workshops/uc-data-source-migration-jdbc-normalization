package com.workshop.loanservice;

import com.workshop.loanservice.service.ReadMode;
import com.workshop.loanservice.service.ReadModeHolder;
import com.workshop.loanservice.service.ShadowReadComparator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dual-read feature flag switched at runtime through /admin/read-mode.
 *
 * To make the two sources distinguishable, some tests change one legacy payment's status code
 * after the startup migration (legacy says Reversed, modern still says Posted). The row is
 * restored after each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReadModeAdminTest {

    private static final String PAYMENTS = "/api/loans/LN-2019-00142/payments";
    private static final String CHANGED_PAYMENT = "PMT-2025120001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ReadModeHolder readMode;

    @Autowired
    private ShadowReadComparator shadow;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void restore() {
        setLegacyPaymentStatus("PST");
        readMode.set(ReadMode.MODERN);
        shadow.reset();
    }

    @Test
    void defaultModeIsModern() throws Exception {
        mockMvc.perform(get("/admin/read-mode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("MODERN"))
                .andExpect(jsonPath("$.shadow.mismatches").value(0));
    }

    @Test
    void switchingModeChangesTheSourceOfTheNextRead() throws Exception {
        setLegacyPaymentStatus("REV");

        mockMvc.perform(get(PAYMENTS)).andExpect(jsonPath("$[0].status").value("Posted"));

        mockMvc.perform(put("/admin/read-mode").param("mode", "legacy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("LEGACY"));
        mockMvc.perform(get(PAYMENTS)).andExpect(jsonPath("$[0].status").value("Reversed"));

        mockMvc.perform(put("/admin/read-mode").param("mode", "Modern"))
                .andExpect(jsonPath("$.mode").value("MODERN"));
        mockMvc.perform(get(PAYMENTS)).andExpect(jsonPath("$[0].status").value("Posted"));
    }

    @Test
    void shadowServesLegacyAndRecordsMismatches() throws Exception {
        setLegacyPaymentStatus("REV");
        mockMvc.perform(put("/admin/read-mode").param("mode", "shadow"))
                .andExpect(jsonPath("$.mode").value("SHADOW"));

        mockMvc.perform(get(PAYMENTS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("Reversed"));
        mockMvc.perform(get("/api/loans")).andExpect(status().isOk());
        // MockMvc rethrows unhandled exceptions; the real HTTP 500 is covered by NotFoundBehaviourTest.
        assertThatThrownBy(() -> mockMvc.perform(get("/api/loans/LN-UNKNOWN")))
                .hasRootCauseMessage("Loan not found: LN-UNKNOWN");

        mockMvc.perform(get("/admin/read-mode"))
                .andExpect(jsonPath("$.shadow.comparisons").value(3))
                .andExpect(jsonPath("$.shadow.mismatches").value(1))
                .andExpect(jsonPath("$.shadow.recentMismatches[0].operation")
                        .value("getPaymentsByLoan(LN-2019-00142)"))
                .andExpect(jsonPath("$.shadow.recentMismatches[0].served", containsString("Reversed")))
                .andExpect(jsonPath("$.shadow.recentMismatches[0].shadow", containsString("Posted")));

        mockMvc.perform(delete("/admin/read-mode/shadow-stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shadow.comparisons").value(0))
                .andExpect(jsonPath("$.shadow.mismatches").value(0));
    }

    @Test
    void invalidOrMissingModeIsRejectedAndLeavesModeUnchanged() throws Exception {
        mockMvc.perform(put("/admin/read-mode").param("mode", "both"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("expected one of [modern, legacy, shadow]")));
        mockMvc.perform(put("/admin/read-mode"))
                .andExpect(status().isBadRequest());

        assertThat(readMode.get()).isEqualTo(ReadMode.MODERN);
    }

    private void setLegacyPaymentStatus(String code) {
        jdbc.update("UPDATE CDW_PMT_HIST SET PMT_STAT_CD = ? WHERE PMT_SEQ_NBR = ?", code, CHANGED_PAYMENT);
    }
}
