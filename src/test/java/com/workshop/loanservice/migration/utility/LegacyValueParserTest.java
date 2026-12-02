package com.workshop.loanservice.migration.utility;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    private final LegacyValueParser parser = new LegacyValueParser();

    @Test
    void datesAreStrictMonthDayYear() {
        assertThat(parser.date("03/15/1978")).isEqualTo(LocalDate.of(1978, 3, 15));
        assertThat(parser.date("02/29/2024")).isEqualTo(LocalDate.of(2024, 2, 29));
        for (String bad : new String[] {"02/30/2024", "13/01/2024", "2024-01-01", "1/5/2024", "02/29/2023"}) {
            assertThatThrownBy(() -> parser.date(bad)).as(bad).isInstanceOf(InvalidLegacyValueException.class)
                    .extracting("reason").isEqualTo("INVALID_DATE");
        }
    }

    @Test
    void amountsLoseCommasAndTakeTheColumnScale() {
        assertThat(parser.decimal("285,000", 12, 2)).isEqualTo(new BigDecimal("285000.00"));
        assertThat(parser.decimal("1,487.02", 10, 2)).isEqualTo(new BigDecimal("1487.02"));
        assertThat(parser.decimal("4.750", 5, 3)).isEqualTo(new BigDecimal("4.750"));
        assertThat(parser.decimal("82.5", 5, 2)).isEqualTo(new BigDecimal("82.50"));
        assertThat(parser.decimal("1.500", 10, 2)).isEqualTo(new BigDecimal("1.50"));
        assertThat(parser.decimal("0", 12, 2)).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void badAmountsAreRejected() {
        assertReason(() -> parser.decimal("N/A", 10, 2), "INVALID_NUMBER");
        assertReason(() -> parser.decimal("1,48,7.02", 10, 2), "INVALID_NUMBER");
        assertReason(() -> parser.decimal("1,487.025", 10, 2), "TOO_MANY_DECIMALS");
        assertReason(() -> parser.decimal("100,000,000.00", 10, 2), "OUT_OF_RANGE");
        assertReason(() -> parser.decimal("12,345,678,901", 12, 2), "OUT_OF_RANGE");
    }

    @Test
    void integersAreWholeNumbers() {
        assertThat(parser.integer("745")).isEqualTo(745);
        assertReason(() -> parser.integer("7.5"), "INVALID_INTEGER");
        assertReason(() -> parser.integer("abc"), "INVALID_INTEGER");
        assertReason(() -> parser.integer("99999999999"), "OUT_OF_RANGE");
    }

    private static void assertReason(Runnable call, String reason) {
        assertThatThrownBy(call::run).isInstanceOf(InvalidLegacyValueException.class).extracting("reason").isEqualTo(reason);
    }
}
