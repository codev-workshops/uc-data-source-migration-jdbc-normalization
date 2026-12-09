package com.workshop.loanservice;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class LoanServiceApplicationTests {

    @Autowired
    private LoanService loanService;

    @Test
    void contextLoads() {
    }

    @Test
    void getPaymentsByLoan_filtersByDateRangeAndTypeAgainstLegacyH2() {
        Page<PaymentDto> all = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, "Regular", PageRequest.of(0, 10));
        assertThat(all.getTotalElements()).isEqualTo(2);
        assertThat(all.getContent().get(0).getPaymentDate()).isEqualTo("12/15/2025");
        assertThat(all.getContent().get(1).getPaymentDate()).isEqualTo("11/15/2025");

        Page<PaymentDto> decemberOnly = loanService.getPaymentsByLoan(
                "LN-2019-00142",
                LocalDate.of(2025, 12, 1),
                LocalDate.of(2025, 12, 31),
                null,
                PageRequest.of(0, 10));
        assertThat(decemberOnly.getTotalElements()).isEqualTo(1);
        assertThat(decemberOnly.getContent().get(0).getPaymentId()).isEqualTo("PMT-2025120001");
    }
}
