package com.workshop.loanservice.migration.perf;

import com.workshop.loanservice.migration.perf.PerfDataGenerator.Dataset;
import com.workshop.loanservice.migration.perf.PerfDataGenerator.Tier;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PerfDataGeneratorTest {

    private final PerfDataGenerator generator = new PerfDataGenerator();

    @Test
    void theSameSeedGivesTheSameData() {
        Dataset first = generator.generate(Tier.SMALL, PerfDataGenerator.SEED);
        assertThat(first.sameAs(generator.generate(Tier.SMALL, PerfDataGenerator.SEED))).isTrue();
        assertThat(first.sameAs(generator.generate(Tier.SMALL, PerfDataGenerator.SEED + 1))).isFalse();
    }

    @Test
    void smallTierHasTheDocumentedSizeAndUniqueKeys() {
        Dataset data = generator.generate(Tier.SMALL, PerfDataGenerator.SEED);
        assertThat(List.of(data.borrowers().size(), data.products().size(), data.loans().size(), data.payments().size()))
                .containsExactly(1_000, 20, 2_000, 24_000);
        assertThat(keys(data.loans())).hasSize(2_000);
        assertThat(keys(data.payments())).hasSize(24_000);
        assertThat(data.loans().stream().map(l -> l[1]).collect(Collectors.toSet())).hasSize(1_000);
    }

    @Test
    void mostLoansHavePaymentsAcrossAYearBoundary() {
        Dataset data = generator.generate(Tier.SMALL, PerfDataGenerator.SEED);
        long crossing = data.payments().stream()
                .collect(Collectors.groupingBy(p -> p[1], Collectors.mapping(p -> ((String) p[2]).substring(6), Collectors.toSet())))
                .values().stream().filter(years -> years.size() > 1).count();
        assertThat(crossing).isGreaterThan(1_600);
    }

    @Test
    void rowsAvoidTheKnownDataQualityPatterns() {
        Dataset data = generator.generate(Tier.SMALL, PerfDataGenerator.SEED);
        assertThat(data.borrowers()).allSatisfy(b -> assertThat(b[19]).isEqualTo("PRI"));
        assertThat(data.loans()).filteredOn(l -> "ACT".equals(l[15])).allSatisfy(l -> assertThat(l[16]).isEqualTo("0"));
        assertThat(data.payments()).allSatisfy(p -> assertThat(p[7]).isEqualTo("0.00"));
    }

    private static Set<Object> keys(List<Object[]> rows) {
        Set<Object> keys = new HashSet<>();
        rows.forEach(r -> keys.add(r[0]));
        return keys;
    }
}
