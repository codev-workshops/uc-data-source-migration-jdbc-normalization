package com.workshop.loanservice.controller;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.exception.GlobalExceptionHandler;
import com.workshop.loanservice.exception.LoanNotFoundException;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LoanController.class)
@Import(GlobalExceptionHandler.class)
class LoanControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private LoanService loanService;

    @Test
    void getPayments_defaultPage_returns200WithPageMetadata() throws Exception {
        PaymentDto dto = samplePaymentDto();
        Page<PaymentDto> page = new PageImpl<>(List.of(dto), PageRequest.of(0, 20), 1);

        when(loanService.getPaymentsByLoan(eq("LN-2019-00142"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(page);

        mockMvc.perform(get("/api/loans/LN-2019-00142/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].paymentId").value("PMT-2025120001"))
                .andExpect(jsonPath("$.content[0].type").value("Regular"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.number").value(0))
                .andExpect(jsonPath("$.size").value(20));
    }

    @Test
    void getPayments_paginationParamsPassedThrough() throws Exception {
        Page<PaymentDto> emptyPage = new PageImpl<>(List.of(), PageRequest.of(1, 5), 10);

        when(loanService.getPaymentsByLoan(eq("LN-2019-00142"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(emptyPage);

        mockMvc.perform(get("/api/loans/LN-2019-00142/payments")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(10))
                .andExpect(jsonPath("$.totalPages").value(2));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(loanService).getPaymentsByLoan(eq("LN-2019-00142"), isNull(), isNull(), isNull(), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    void getPayments_filterParamsForwardedToService() throws Exception {
        LocalDate from = LocalDate.of(2025, 11, 1);
        LocalDate to = LocalDate.of(2025, 12, 31);
        Page<PaymentDto> page = new PageImpl<>(List.of(samplePaymentDto()), PageRequest.of(0, 20), 1);

        when(loanService.getPaymentsByLoan(eq("LN-2019-00142"), eq(from), eq(to), eq("Regular"), any(Pageable.class)))
                .thenReturn(page);

        mockMvc.perform(get("/api/loans/LN-2019-00142/payments")
                        .param("fromDate", "2025-11-01")
                        .param("toDate", "2025-12-31")
                        .param("type", "Regular"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));

        verify(loanService).getPaymentsByLoan(eq("LN-2019-00142"), eq(from), eq(to), eq("Regular"), any(Pageable.class));
    }

    @Test
    void getPayments_unknownLoan_returns404() throws Exception {
        when(loanService.getPaymentsByLoan(eq("LN-UNKNOWN"), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenThrow(new LoanNotFoundException("LN-UNKNOWN"));

        mockMvc.perform(get("/api/loans/LN-UNKNOWN/payments"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Loan not found: LN-UNKNOWN"));
    }

    @Test
    void getPayments_invalidDateFormat_returns400() throws Exception {
        mockMvc.perform(get("/api/loans/LN-2019-00142/payments")
                        .param("fromDate", "12/15/2025"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void getPayments_invalidType_returns400() throws Exception {
        when(loanService.getPaymentsByLoan(eq("LN-2019-00142"), isNull(), isNull(), eq("BOGUS"), any(Pageable.class)))
                .thenThrow(new IllegalArgumentException("Unknown payment type: BOGUS"));

        mockMvc.perform(get("/api/loans/LN-2019-00142/payments")
                        .param("type", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Unknown payment type: BOGUS"));
    }

    private PaymentDto samplePaymentDto() {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId("PMT-2025120001");
        dto.setLoanAccountNumber("LN-2019-00142");
        dto.setPaymentDate("12/15/2025");
        dto.setTotalAmount(new BigDecimal("1487.02"));
        dto.setPrincipalAmount(new BigDecimal("456.78"));
        dto.setInterestAmount(new BigDecimal("1074.69"));
        dto.setEscrowAmount(new BigDecimal("355.55"));
        dto.setLateFee(new BigDecimal("0.00"));
        dto.setType("Regular");
        dto.setStatus("Posted");
        return dto;
    }
}
