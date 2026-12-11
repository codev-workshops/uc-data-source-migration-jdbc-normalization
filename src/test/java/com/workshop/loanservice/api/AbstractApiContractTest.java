package com.workshop.loanservice.api;

import com.workshop.loanservice.golden.GoldenFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API contract suite run once per datasource mode (subclasses set {@code app.datasource.mode}).
 * Positive cases compare every endpoint with the Phase 0 legacy golden files.
 */
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class AbstractApiContractTest {

    @Autowired
    protected MockMvc mvc;

    /** Legacy must match the golden files exactly; typed DECIMAL columns may differ in scale only. */
    protected abstract boolean exactNumericScale();

    static Stream<Map.Entry<String, String>> goldenEndpoints() {
        return GoldenFiles.endpoints().entrySet().stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("goldenEndpoints")
    void endpointMatchesGoldenFile(Map.Entry<String, String> golden) throws Exception {
        String body = mvc.perform(get(golden.getValue()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andReturn().getResponse().getContentAsString();
        GoldenFiles.assertMatches(golden.getKey(), body, exactNumericScale());
    }

    @Test
    void loanDetailFieldLevel() throws Exception {
        mvc.perform(get("/api/loans/{id}", "LN-2019-00142"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanAccountNumber").value("LN-2019-00142"))
                .andExpect(jsonPath("$.borrowerName").value("James Mitchell"))
                .andExpect(jsonPath("$.interestRate").value(4.75))
                .andExpect(jsonPath("$.currentBalance").value(271432.56))
                .andExpect(jsonPath("$.status").value("Active"))
                .andExpect(jsonPath("$.originationDate").value("02/15/2019"))
                .andExpect(jsonPath("$.propertyType").value("Single Family Residence"));
    }

    @Test
    void listsHaveExpectedSizes() throws Exception {
        mvc.perform(get("/api/loans")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(5)));
        mvc.perform(get("/api/borrowers")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].loans").value(nullValue()));
        mvc.perform(get("/api/loans/{id}/payments", "LN-2019-00142")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].paymentDate").value("12/15/2025"));
    }

    @Test
    void unknownLoanReturns404WithErrorBody() throws Exception {
        expectNotFound(mvc.perform(get("/api/loans/{id}", "LN-0000-00000")),
                "Loan not found: LN-0000-00000", "/api/loans/LN-0000-00000");
    }

    @Test
    void unknownBorrowerReturns404WithErrorBody() throws Exception {
        expectNotFound(mvc.perform(get("/api/borrowers/{id}", "B-99999")),
                "Borrower not found: B-99999", "/api/borrowers/B-99999");
    }

    @ParameterizedTest
    @ValueSource(strings = {"LN 2019 00142", "ln-2019-00142", "' OR '1'='1", "%00", "-1",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX"})
    void malformedIdsReturn404(String id) throws Exception {
        mvc.perform(get("/api/loans/{id}", id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Loan not found: " + id));
        mvc.perform(get("/api/borrowers/{id}", id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Borrower not found: " + id));
    }

    @Test
    void paymentsForUnknownLoanAreAnEmptyList() throws Exception {
        mvc.perform(get("/api/loans/{id}/payments", "LN-0000-00000"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void unknownRouteReturns404WithErrorBody() throws Exception {
        expectNotFound(mvc.perform(get("/api/payments/loan/LN-2019-00142")),
                "No endpoint GET /api/payments/loan/LN-2019-00142", "/api/payments/loan/LN-2019-00142");
    }

    @Test
    void writesAreNotSupported() throws Exception {
        mvc.perform(post("/api/loans")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.error").value("Method Not Allowed"));
    }

    @Test
    void adminMigrationEndpointIsDisabledByDefault() throws Exception {
        mvc.perform(post("/api/admin/migrate")).andExpect(status().isNotFound());
    }

    private static void expectNotFound(ResultActions result, String message, String path) throws Exception {
        result.andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value(message))
                .andExpect(jsonPath("$.path").value(path));
    }
}
