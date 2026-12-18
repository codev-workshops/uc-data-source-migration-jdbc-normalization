package com.workshop.loanservice;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties =
        "spring.datasource.url=jdbc:h2:mem:openapi_test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class OpenApiAndErrorHandlingTests {

  private final MockMvc mockMvc;

  @Autowired
  OpenApiAndErrorHandlingTests(MockMvc mockMvc) {
    this.mockMvc = mockMvc;
  }

  @Test
  void apiDocsEndpointReturnsOpenApiSpec() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.info.title").value("Loan Service API"))
        .andExpect(jsonPath("$.info.version").value("1.0"))
        .andExpect(
            jsonPath("$.info.description")
                .value("Inquiry API for legacy loan accounts, borrowers, and payments"))
        .andExpect(jsonPath("$.tags[*].name", hasItem("Loans")))
        .andExpect(jsonPath("$.tags[*].name", hasItem("Borrowers")))
        .andExpect(jsonPath("$.paths['/api/loans'].get.responses['200']").exists())
        .andExpect(jsonPath("$.paths['/api/loans/{id}'].get.responses['200']").exists())
        .andExpect(jsonPath("$.paths['/api/loans/{id}'].get.responses['404']").exists())
        .andExpect(
            jsonPath("$.paths['/api/loans/{loanId}/payments'].get.responses['200']").exists())
        .andExpect(
            jsonPath("$.paths['/api/loans/{loanId}/payments'].get.responses['404']").exists())
        .andExpect(jsonPath("$.paths['/api/borrowers'].get.responses['200']").exists())
        .andExpect(jsonPath("$.paths['/api/borrowers/{id}'].get.responses['200']").exists())
        .andExpect(jsonPath("$.paths['/api/borrowers/{id}'].get.responses['404']").exists())
        .andExpect(jsonPath("$.components.schemas.LoanSummaryDto").exists())
        .andExpect(jsonPath("$.components.schemas.BorrowerDto").exists())
        .andExpect(jsonPath("$.components.schemas.PaymentDto").exists())
        .andExpect(jsonPath("$.components.schemas.ErrorResponse").exists());
  }

  @Test
  void swaggerUiRedirectsAndRenders() throws Exception {
    mockMvc
        .perform(get("/swagger-ui.html"))
        .andExpect(status().is3xxRedirection())
        .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));

    mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
  }

  @Test
  void getUnknownLoanReturns404WithErrorResponse() throws Exception {
    mockMvc
        .perform(get("/api/loans/UNKNOWN-999"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.timestamp", notNullValue()))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("Not Found"))
        .andExpect(jsonPath("$.message").value("Loan not found: UNKNOWN-999"))
        .andExpect(jsonPath("$.path").value("/api/loans/UNKNOWN-999"));
  }

  @Test
  void getPaymentsForUnknownLoanReturns404WithErrorResponse() throws Exception {
    mockMvc
        .perform(get("/api/loans/UNKNOWN-999/payments"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.timestamp", notNullValue()))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("Not Found"))
        .andExpect(jsonPath("$.message").value("Loan not found: UNKNOWN-999"))
        .andExpect(jsonPath("$.path").value("/api/loans/UNKNOWN-999/payments"));
  }

  @Test
  void getUnknownBorrowerReturns404WithErrorResponse() throws Exception {
    mockMvc
        .perform(get("/api/borrowers/UNKNOWN-999"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.timestamp", notNullValue()))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("Not Found"))
        .andExpect(jsonPath("$.message").value("Borrower not found: UNKNOWN-999"))
        .andExpect(jsonPath("$.path").value("/api/borrowers/UNKNOWN-999"));
  }

  @Test
  void unknownPathReturns404Not500() throws Exception {
    mockMvc
        .perform(get("/api/does-not-exist"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("Not Found"))
        .andExpect(jsonPath("$.path").value("/api/does-not-exist"));
  }

  @Test
  void unsupportedHttpMethodReturns405Not500() throws Exception {
    mockMvc
        .perform(post("/api/loans"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.status").value(405))
        .andExpect(jsonPath("$.error").value("Method Not Allowed"))
        .andExpect(jsonPath("$.path").value("/api/loans"));
  }
}
