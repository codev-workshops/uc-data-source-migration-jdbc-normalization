package com.workshop.loanservice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.dto.PaymentDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShadowReadComparatorTest {

    private final ShadowReadComparator shadow = new ShadowReadComparator(new ObjectMapper());

    @Test
    void numericScaleDifferenceIsNotAMismatch() {
        PaymentDto legacy = payment("1487.02", "0");
        PaymentDto modern = payment("1487.02", "0.00");

        PaymentDto served = shadow.read("op", () -> legacy, () -> modern);

        assertThat(served).isSameAs(legacy);
        assertThat(shadow.stats().comparisons()).isEqualTo(1);
        assertThat(shadow.stats().mismatches()).isZero();
    }

    @Test
    void valueDifferenceIsRecordedButPrimaryIsServed() {
        List<PaymentDto> served = shadow.read("op",
                () -> List.of(payment("1487.02", "0")),
                () -> List.of(payment("1887.02", "0")));

        assertThat(served.get(0).getTotalAmount()).isEqualByComparingTo("1487.02");
        assertThat(shadow.stats().mismatches()).isEqualTo(1);
        ShadowReadComparator.Mismatch mismatch = shadow.stats().recentMismatches().get(0);
        assertThat(mismatch.operation()).isEqualTo("op");
        assertThat(mismatch.served()).contains("1487.02");
        assertThat(mismatch.shadow()).contains("1887.02");
    }

    @Test
    void shadowFailureDoesNotAffectTheResponse() {
        String served = shadow.read("op", () -> "ok", () -> {
            throw new IllegalStateException("modern down");
        });

        assertThat(served).isEqualTo("ok");
        assertThat(shadow.stats().mismatches()).isEqualTo(1);
        assertThat(shadow.stats().recentMismatches().get(0).shadow())
                .isEqualTo("IllegalStateException: modern down");
    }

    @Test
    void primaryFailureIsRethrownAndMatchesWhenBothFail() {
        RuntimeException notFound = new RuntimeException("Loan not found: X");

        assertThatThrownBy(() -> shadow.read("op", () -> {
            throw notFound;
        }, () -> {
            throw new RuntimeException("Loan not found: X");
        })).isSameAs(notFound);
        assertThat(shadow.stats().mismatches()).isZero();
    }

    @Test
    void primaryFailureWithShadowSuccessIsAMismatch() {
        assertThatThrownBy(() -> shadow.read("op", () -> {
            throw new RuntimeException("legacy down");
        }, () -> "value")).hasMessage("legacy down");
        assertThat(shadow.stats().mismatches()).isEqualTo(1);
    }

    @Test
    void keepsOnlyTheMostRecentMismatches() {
        for (int i = 0; i < 25; i++) {
            int n = i;
            shadow.read("op" + n, () -> n, () -> -n - 1);
        }
        assertThat(shadow.stats().mismatches()).isEqualTo(25);
        assertThat(shadow.stats().recentMismatches()).hasSize(20);
        assertThat(shadow.stats().recentMismatches().get(0).operation()).isEqualTo("op24");

        shadow.reset();
        assertThat(shadow.stats().comparisons()).isZero();
        assertThat(shadow.stats().recentMismatches()).isEmpty();
    }

    private static PaymentDto payment(String total, String lateFee) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId("PMT-1");
        dto.setTotalAmount(new BigDecimal(total));
        dto.setLateFee(new BigDecimal(lateFee));
        dto.setStatus("Posted");
        return dto;
    }
}
