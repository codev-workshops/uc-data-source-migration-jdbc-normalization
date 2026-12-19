package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    @Test
    void parsesAmountsWithThousandsSeparators() {
        assertThat(LegacyValueParser.amount("C", "285,000")).isEqualByComparingTo("285000");
        assertThat(LegacyValueParser.amount("C", "1,487.02")).isEqualByComparingTo("1487.02");
        assertThat(LegacyValueParser.amount("C", " 1,500,000 ")).isEqualByComparingTo("1500000");
        assertThat(LegacyValueParser.amount("C", "0")).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void blankValuesBecomeNull() {
        assertThat(LegacyValueParser.amount("C", null)).isNull();
        assertThat(LegacyValueParser.amount("C", "  ")).isNull();
        assertThat(LegacyValueParser.date("C", "")).isNull();
        assertThat(LegacyValueParser.integer("C", null)).isNull();
        assertThat(LegacyValueParser.text(" ")).isNull();
        assertThat(LegacyValueParser.expandCode(null, LegacyCodes.LOAN_STATUS)).isNull();
    }

    @Test
    void rejectsMalformedNumbers() {
        assertThatThrownBy(() -> LegacyValueParser.amount("PMT_AMT", "12,34.5"))
                .isInstanceOf(MalformedLegacyValueException.class)
                .hasMessageContaining("PMT_AMT");
        assertThatThrownBy(() -> LegacyValueParser.amount("PMT_AMT", "$100"))
                .isInstanceOf(MalformedLegacyValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.decimal("LN_INT_RT", "4,75"))
                .isInstanceOf(MalformedLegacyValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.integer("BORR_CRDT_SCR", "7x5"))
                .isInstanceOf(MalformedLegacyValueException.class);
    }

    @Test
    void parsesDatesStrictly() {
        assertThat(LegacyValueParser.date("C", "02/15/2019")).isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(LegacyValueParser.timestamp("C", "12/01/2025")).isEqualTo(LocalDateTime.of(2025, 12, 1, 0, 0));
        assertThatThrownBy(() -> LegacyValueParser.date("C", "02/30/2020"))
                .isInstanceOf(MalformedLegacyValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.date("C", "2020-01-01"))
                .isInstanceOf(MalformedLegacyValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.date("C", "13/01/2020"))
                .isInstanceOf(MalformedLegacyValueException.class);
    }

    @Test
    void requiredValuesMustBePresent() {
        assertThatThrownBy(() -> LegacyValueParser.requiredAmount("LN_ORIG_AMT", ""))
                .isInstanceOf(MalformedLegacyValueException.class)
                .hasMessageContaining("required");
    }

    @Test
    void expandsCodesAndKeepsUnknownCodes() {
        assertThat(LegacyValueParser.expandCode("ACT", LegacyCodes.LOAN_STATUS)).isEqualTo("ACTIVE");
        assertThat(LegacyValueParser.expandCode("FRB", LegacyCodes.LOAN_STATUS)).isEqualTo("FORBEARANCE");
        assertThat(LegacyValueParser.expandCode("SFR", LegacyCodes.PROPERTY_TYPE)).isEqualTo("Single Family");
        assertThat(LegacyValueParser.expandCode("XYZ", LegacyCodes.LOAN_STATUS)).isEqualTo("XYZ");
        assertThat(LegacyValueParser.activeFlag("C", "ACT")).isTrue();
        assertThat(LegacyValueParser.activeFlag("C", "INA")).isFalse();
        assertThatThrownBy(() -> LegacyValueParser.activeFlag("C", "Y"))
                .isInstanceOf(MalformedLegacyValueException.class);
    }

    @Test
    void rejectsValuesThatDoNotFitTheTargetColumn() {
        assertThat(LegacyValueParser.amount("C", "285,000", 12, 2)).isEqualByComparingTo("285000");
        assertThat(LegacyValueParser.amount("C", "99,999,999.990", 10, 2)).isEqualByComparingTo("99999999.99");
        assertThat(LegacyValueParser.decimal("C", "4.750", 5, 3)).isEqualByComparingTo("4.75");
        assertThat(LegacyValueParser.amount("C", " ", 10, 2)).isNull();

        assertThatThrownBy(() -> LegacyValueParser.amount("C", "100.125", 10, 2))
                .isInstanceOf(MalformedLegacyValueException.class).hasMessageContaining("DECIMAL(10,2)");
        assertThatThrownBy(() -> LegacyValueParser.amount("C", "123,456,789.00", 10, 2))
                .isInstanceOf(MalformedLegacyValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.requiredDecimal("C", "100.5", 5, 3))
                .isInstanceOf(MalformedLegacyValueException.class);
    }
}
