package com.workshop.loanservice.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DualReadComparatorTest {

    private final DualReadComparator comparator = new DualReadComparator();

    @Test
    void numbersCompareByValue() {
        assertThat(comparator.compare("op", Map.of("amount", new BigDecimal("285000")),
                Map.of("amount", new BigDecimal("285000.00")))).isEmpty();
        assertThat(comparator.mismatches()).isZero();
    }

    @Test
    void reportsFieldDifferencesWithPaths() {
        List<String> diffs = comparator.compare("op",
                List.of(Map.of("status", "Active", "amount", 1)),
                List.of(Map.of("status", "ACTIVE", "amount", 2)));
        assertThat(diffs).containsExactlyInAnyOrder("$[0].status: legacy=\"Active\" modern=\"ACTIVE\"",
                "$[0].amount: legacy=1 modern=2");
        assertThat(comparator.mismatches()).isEqualTo(1);
        assertThat(comparator.comparisons()).isEqualTo(1);
    }

    @Test
    void reportsMissingFieldsAndSizeDifferences() {
        assertThat(comparator.compare("op", Map.of("a", 1), Map.of("b", 1))).hasSize(2);
        assertThat(comparator.compare("op", List.of(1, 2), List.of(1))).containsExactly("$: legacy size=2 modern size=1");
    }

    @Test
    void unwrapsOptionals() {
        assertThat(comparator.compare("op", Optional.empty(), Optional.empty())).isEmpty();
        assertThat(comparator.compare("op", Optional.of(Map.of("a", 1)), Optional.empty())).hasSize(1);
    }
}
