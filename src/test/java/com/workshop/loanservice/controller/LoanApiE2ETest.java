package com.workshop.loanservice.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:testdb-${random.uuid};DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class LoanApiE2ETest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void getAllLoansReturns200AndFiveLoans() throws Exception {
        mockMvc.perform(get("/api/loans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].loanAccountNumber").isNotEmpty())
                .andExpect(jsonPath("$[0].originalAmount").isNumber())
                .andExpect(jsonPath("$[0].status", is("Active")));
    }

    @Test
    void getLoanByIdReturns200AndExpectedJsonStructure() throws Exception {
        mockMvc.perform(get("/api/loans/LN-2019-00142"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanAccountNumber", is("LN-2019-00142")))
                .andExpect(jsonPath("$.borrowerName", is("James Mitchell")))
                .andExpect(jsonPath("$.productDescription", is("30-Year Fixed Rate Mortgage")))
                .andExpect(jsonPath("$.originalAmount", is(285000.00)))
                .andExpect(jsonPath("$.currentBalance", is(271432.56)))
                .andExpect(jsonPath("$.interestRate", is(4.750)))
                .andExpect(jsonPath("$.monthlyPayment", is(1487.02)))
                .andExpect(jsonPath("$.status", is("Active")))
                .andExpect(jsonPath("$.originationDate", is("02/15/2019")))
                .andExpect(jsonPath("$.propertyAddress", is("742 Elm Street, Springfield, IL 62701")))
                .andExpect(jsonPath("$.propertyType", is("Single Family Residence")));
    }

    @Test
    void getLoanByIdReturns404WhenNotFound() throws Exception {
        mockMvc.perform(get("/api/loans/LN-DOES-NOT-EXIST"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getLoanPaymentsReturns200OrderedByPaymentDateDesc() throws Exception {
        mockMvc.perform(get("/api/loans/LN-2019-00142/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].paymentId", is("PMT-2025120001")))
                .andExpect(jsonPath("$[0].paymentDate", is("12/15/2025")))
                .andExpect(jsonPath("$[0].totalAmount", is(1487.02)))
                .andExpect(jsonPath("$[0].type", is("Regular")))
                .andExpect(jsonPath("$[0].status", is("Posted")))
                .andExpect(jsonPath("$[1].paymentId", is("PMT-2025110001")))
                .andExpect(jsonPath("$[1].paymentDate", is("11/15/2025")));
    }

    @Test
    void getAllBorrowersReturns200AndFiveBorrowers() throws Exception {
        mockMvc.perform(get("/api/borrowers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].id").isNotEmpty())
                .andExpect(jsonPath("$[0].fullName").isNotEmpty())
                .andExpect(jsonPath("$[0].loans", nullValue()));
    }

    @Test
    void getBorrowerByIdReturns200WithNestedLoans() throws Exception {
        mockMvc.perform(get("/api/borrowers/B-10005"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is("B-10005")))
                .andExpect(jsonPath("$.fullName", is("Robert Williams")))
                .andExpect(jsonPath("$.creditScore", is(658)))
                .andExpect(jsonPath("$.employmentStatus", is("RETIRED")))
                .andExpect(jsonPath("$.loans", hasSize(1)))
                .andExpect(jsonPath("$.loans[0].loanAccountNumber", is("LN-2017-00034")));
    }

    @Test
    void getBorrowerByIdReturns404WhenNotFound() throws Exception {
        mockMvc.perform(get("/api/borrowers/B-99999"))
                .andExpect(status().isNotFound());
    }
}
