package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    @Test
    void parsesLegacyDates() {
        assertThat(LegacyValueParser.date("D", "02/15/2019")).isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(LegacyValueParser.timestamp("D", "12/01/2025")).isEqualTo(LocalDateTime.of(2025, 12, 1, 0, 0));
        assertThat(LegacyValueParser.date("D", " ")).isNull();
        assertThat(LegacyValueParser.date("D", null)).isNull();
    }

    @Test
    void rejectsMalformedDates() {
        assertThatThrownBy(() -> LegacyValueParser.date("LN_ORIG_DT", "2019-02-15"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LN_ORIG_DT");
        assertThatThrownBy(() -> LegacyValueParser.date("D", "02/30/2019"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stripsCommasFromAmounts() {
        assertThat(LegacyValueParser.amount("A", "1,500,000")).isEqualByComparingTo("1500000");
        assertThat(LegacyValueParser.amount("A", "271,432.56")).isEqualByComparingTo(new BigDecimal("271432.56"));
        assertThat(LegacyValueParser.amount("A", "0")).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(LegacyValueParser.amount("A", "")).isNull();
        assertThatThrownBy(() -> LegacyValueParser.amount("A", "12x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesIntegers() {
        assertThat(LegacyValueParser.integer("I", "745")).isEqualTo(745);
        assertThat(LegacyValueParser.integer("I", null)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.integer("I", "7.5"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void expandsStatusCodes() {
        assertThat(LegacyValueParser.borrowerStatus("S", "ACT")).isEqualTo("ACTIVE");
        assertThat(LegacyValueParser.borrowerStatus("S", "INA")).isEqualTo("INACTIVE");
        assertThat(LegacyValueParser.productActive("S", "ACT")).isTrue();
        assertThat(LegacyValueParser.productActive("S", "INA")).isFalse();
        assertThat(LegacyValueParser.loanStatus("S", "FRB")).isEqualTo("FORBEARANCE");
        assertThat(LegacyValueParser.loanStatus("S", "DFT")).isEqualTo("DEFAULT");
        assertThat(LegacyValueParser.propertyType("S", "CND")).isEqualTo("Condominium");
        assertThat(LegacyValueParser.paymentType("S", "PRE")).isEqualTo("PREPAYMENT");
        assertThat(LegacyValueParser.paymentStatus("S", "PST")).isEqualTo("POSTED");
        assertThatThrownBy(() -> LegacyValueParser.loanStatus("LN_STAT_CD", "XYZ"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown code");
    }
}
