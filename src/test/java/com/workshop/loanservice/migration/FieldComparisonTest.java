package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class FieldComparisonTest {

    @Test
    void blankOptionalIntegerMatchesNull() {
        ReconciliationService.FieldComparison c = new ReconciliationService.FieldComparison("B-1");
        c.integer("BORR_CRDT_SCR", " ", null);
        c.integer("BORR_CRDT_SCR", null, null);
        c.integer("LN_DLQ_DAYS", " 007 ", 7);
        assertThat(c.mismatches()).isEmpty();
        c.integer("LN_DLQ_DAYS", "7", 8);
        assertThat(c.mismatches()).containsExactly("B-1.LN_DLQ_DAYS legacy='7' modern='8'");
    }

    @Test
    void amountsDatesAndTimestamps() {
        ReconciliationService.FieldComparison c = new ReconciliationService.FieldComparison("K");
        c.amount("A", "1,234.50", new BigDecimal("1234.5"));
        c.amount("A", " ", null);
        c.date("D", "02/15/2019", LocalDate.of(2019, 2, 15));
        c.timestamp("T", "", null);
        c.timestamp("T", "02/15/2019", LocalDateTime.of(2019, 2, 15, 0, 0));
        assertThat(c.mismatches()).isEmpty();
        c.amount("A", "1", null);
        c.check("X", false);
        assertThat(c.mismatches()).hasSize(2);
    }
}
