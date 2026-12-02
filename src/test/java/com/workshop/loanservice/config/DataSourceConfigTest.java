package com.workshop.loanservice.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DataSourceConfigTest {

    @Test
    void legacyModeNeverValidatesTheModernSchema() {
        assertThat(DataSourceConfig.ddlAuto(LoanServiceMode.LEGACY, "")).isEqualTo("none");
        assertThat(DataSourceConfig.ddlAuto(LoanServiceMode.LEGACY, null)).isEqualTo("none");
    }

    @Test
    void explicitSettingWins() {
        assertThat(DataSourceConfig.ddlAuto(LoanServiceMode.LEGACY, "validate")).isEqualTo("validate");
    }
}
