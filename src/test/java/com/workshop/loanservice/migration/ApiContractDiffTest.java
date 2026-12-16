package com.workshop.loanservice.migration;

import com.workshop.loanservice.LoanServiceApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiContractDiffTest {

    private static final List<String> ENDPOINTS = List.of(
            "/api/loans",
            "/api/loans/LN-2019-00142",
            "/api/loans/LN-2020-00398",
            "/api/loans/LN-2019-00142/payments",
            "/api/loans/LN-2018-00089/payments",
            "/api/borrowers",
            "/api/borrowers/B-10001",
            "/api/borrowers/B-10005"
    );

    @Test
    void legacyAndModernApiResponsesAreByteIdentical() throws Exception {
        Map<String, String> legacyResponses = captureResponses(false);
        Map<String, String> modernResponses = captureResponses(true);

        for (String endpoint : ENDPOINTS) {
            assertThat(modernResponses.get(endpoint))
                    .as("JSON contract diff for %s", endpoint)
                    .isEqualTo(legacyResponses.get(endpoint));
        }
    }

    private Map<String, String> captureResponses(boolean modernMode) throws Exception {
        SpringApplication app = new SpringApplication(LoanServiceApplication.class);
        app.setWebApplicationType(WebApplicationType.SERVLET);
        String dbName = "diffdb-" + UUID.randomUUID();
        String[] args = new String[]{
                "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1",
                "--migration.etl.enabled=" + modernMode,
                "--migration.modern-schema.enabled=" + modernMode
        };

        try (ConfigurableApplicationContext ctx = app.run(args)) {
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) ctx).build();
            Map<String, String> captured = new LinkedHashMap<>();
            for (String endpoint : ENDPOINTS) {
                String body = mockMvc.perform(get(endpoint))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
                captured.put(endpoint, body);
            }
            return captured;
        }
    }
}
