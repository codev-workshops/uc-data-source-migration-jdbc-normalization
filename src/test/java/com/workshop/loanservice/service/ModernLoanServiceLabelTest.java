package com.workshop.loanservice.service;

import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** The labels and formats the API has always returned, now produced from typed values. */
class ModernLoanServiceLabelTest {

    @Test
    void everyEnumHasTheLegacyLabel() {
        assertThat(Arrays.stream(LoanStatus.values()).map(LoanService::label))
                .containsExactly("Active", "Closed", "Default", "Forbearance");
        assertThat(Arrays.stream(PaymentType.values()).map(LoanService::label))
                .containsExactly("Regular", "Extra", "Partial", "Prepayment");
        assertThat(Arrays.stream(PaymentStatus.values()).map(LoanService::label))
                .containsExactly("Posted", "Reversed", "Non-Sufficient Funds", "Pending");
        assertThat(LoanService.label((LoanStatus) null)).isEqualTo("Unknown");
        assertThat(LoanService.label((PaymentType) null)).isEqualTo("Unknown");
        assertThat(LoanService.label((PaymentStatus) null)).isEqualTo("Unknown");
    }

    @Test
    void datesAreMonthDayYearAndAmountsKeepTheirScale() {
        assertThat(LoanService.date(LocalDate.of(2026, 1, 5))).isEqualTo("01/05/2026");
        assertThat(LoanService.date(null)).isNull();
        assertThat(LoanService.amount(new BigDecimal("285000.00")).toPlainString()).isEqualTo("285000.00");
        assertThat(LoanService.amount(null)).isEqualTo(BigDecimal.ZERO);
    }
}
