package com.workshop.loanservice.service;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModernModeStartupTest {

    @Test
    void modernModeRefusesToStartOnAnEmptyModernSchema() {
        String name = "empty-" + UUID.randomUUID();
        assertThatThrownBy(() -> new SpringApplicationBuilder(LoanServiceApplication.class).web(WebApplicationType.NONE)
                .run("--app.loan-service.mode=modern",
                        "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                        "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY")))
                .hasStackTraceContaining("MODERN schema has no data")
                .hasStackTraceContaining("--migrate");
    }
}
