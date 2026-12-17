package com.workshop.loanservice;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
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
 * Compares API responses served from the modern schema against golden files captured
 * from the legacy-backed application before the migration.
 * <p>
 * Numbers are compared by value: DECIMAL(12,2) columns serialize "285000" as "285000.00"
 * (see DATA_SOURCE_MIGRATION_NOTES.md). Everything else, including array order, must match exactly.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GoldenFileApiTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private static final Comparator<JsonNode> NUMERIC_AWARE = (a, b) -> {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    };

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/api/loans, loans.json",
            "/api/borrowers, borrowers.json",
            "/api/loans/LN-2019-00142, loan_LN-2019-00142.json",
            "/api/loans/LN-2020-00398, loan_LN-2020-00398.json",
            "/api/loans/LN-2018-00089, loan_LN-2018-00089.json",
            "/api/loans/LN-2021-00567, loan_LN-2021-00567.json",
            "/api/loans/LN-2017-00034, loan_LN-2017-00034.json",
            "/api/loans/LN-2019-00142/payments, payments_LN-2019-00142.json",
            "/api/loans/LN-2020-00398/payments, payments_LN-2020-00398.json",
            "/api/loans/LN-2018-00089/payments, payments_LN-2018-00089.json",
            "/api/loans/LN-2021-00567/payments, payments_LN-2021-00567.json",
            "/api/loans/LN-2017-00034/payments, payments_LN-2017-00034.json",
            "/api/borrowers/B-10001, borrower_B-10001.json",
            "/api/borrowers/B-10002, borrower_B-10002.json",
            "/api/borrowers/B-10003, borrower_B-10003.json",
            "/api/borrowers/B-10004, borrower_B-10004.json",
            "/api/borrowers/B-10005, borrower_B-10005.json"
    })
    void responseMatchesLegacyGoldenFile(String path, String goldenFile) throws Exception {
        String body = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode actual = MAPPER.readTree(body);
        JsonNode expected;
        try (InputStream in = new ClassPathResource("golden/" + goldenFile).getInputStream()) {
            expected = MAPPER.readTree(in);
        }

        assertThat(actual.equals(NUMERIC_AWARE, expected))
                .as("%s differs from golden/%s%nexpected: %s%nactual:   %s", path, goldenFile, expected, actual)
                .isTrue();
    }
}
