package com.workshop.loanservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.InputStream;
import java.util.Comparator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Compares modern-schema API responses with golden files captured from the legacy implementation.
 * Numbers are compared by value, so 285000 (legacy) equals 285000.00 (DECIMAL(12,2)).
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:golden;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
class GoldenApiComparisonTest {

    private static final Comparator<JsonNode> NUMERIC_AWARE = (a, b) -> {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    };

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/api/loans, loans.json",
            "/api/loans/LN-2019-00142, loan-LN-2019-00142.json",
            "/api/borrowers, borrowers.json",
            "/api/borrowers/B-10001, borrower-B-10001.json",
            "/api/loans/LN-2019-00142/payments, payments-LN-2019-00142.json",
            "/api/loans/LN-2020-00398/payments, payments-LN-2020-00398.json",
            "/api/loans/LN-2018-00089/payments, payments-LN-2018-00089.json",
            "/api/loans/LN-2021-00567/payments, payments-LN-2021-00567.json",
            "/api/loans/LN-2017-00034/payments, payments-LN-2017-00034.json",
            "/api/payments/loan/LN-2019-00142, payments-LN-2019-00142.json",
            "/api/payments/loan/LN-2018-00089, payments-LN-2018-00089.json"
    })
    void matchesLegacyGoldenFile(String path, String goldenFile) throws Exception {
        String body = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode actual = objectMapper.readTree(body);
        JsonNode expected;
        try (InputStream in = new ClassPathResource("golden/" + goldenFile).getInputStream()) {
            expected = objectMapper.readTree(in);
        }

        assertThat(expected.equals(NUMERIC_AWARE, actual))
                .as("Response for %s should match golden/%s%nexpected: %s%nactual:   %s", path, goldenFile, expected, actual)
                .isTrue();
    }
}
