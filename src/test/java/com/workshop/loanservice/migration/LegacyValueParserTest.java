package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    @Test
    void parsesAmountsWithThousandsSeparators() {
        assertThat(LegacyValueParser.amount("f", "1,487.02")).isEqualByComparingTo("1487.02");
        assertThat(LegacyValueParser.amount("f", "1,500,000")).isEqualByComparingTo("1500000");
        assertThat(LegacyValueParser.amount("f", " ")).isNull();
        assertThatThrownBy(() -> LegacyValueParser.amount("PMT_AMT", "12a"))
                .isInstanceOf(LegacyDataException.class).hasMessageContaining("PMT_AMT");
    }

    @Test
    void rejectsValuesThatDoNotFitTheColumn() {
        assertThat(LegacyValueParser.decimal("f", "4.125", 5, 3)).isEqualByComparingTo("4.125");
        assertThatThrownBy(() -> LegacyValueParser.decimal("LN_INT_RT", "4.1255", 5, 3))
                .isInstanceOf(LegacyDataException.class).hasMessageContaining("DECIMAL(5,3)");
        assertThatThrownBy(() -> LegacyValueParser.amount("PMT_AMT", "123,456,789.00", 10, 2))
                .isInstanceOf(LegacyDataException.class);
        assertThatThrownBy(() -> LegacyValueParser.amount("PMT_AMT", "1E999999999", 10, 2))
                .isInstanceOf(LegacyDataException.class).hasMessageContaining("1E+999999999");
    }

    @Test
    void parsesDatesStrictly() {
        assertThat(LegacyValueParser.date("f", "02/28/1990")).isEqualTo(LocalDate.of(1990, 2, 28));
        assertThat(LegacyValueParser.date("f", null)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.date("f", "02/30/2020")).isInstanceOf(LegacyDataException.class);
        assertThatThrownBy(() -> LegacyValueParser.date("f", "2020-02-01")).isInstanceOf(LegacyDataException.class);
    }

    @Test
    void expandsCodes() {
        assertThat(LegacyValueParser.paymentStatus("f", "NSF")).isEqualTo(PaymentStatus.NSF);
        assertThat(LegacyValueParser.productActive("f", "INA")).isFalse();
        assertThat(LegacyValueParser.propertyType("TWN")).isEqualTo("Townhouse");
        assertThat(LegacyValueParser.propertyType("LOT")).isEqualTo("LOT");
        assertThatThrownBy(() -> LegacyValueParser.loanStatus("LN_STAT_CD", "ZZZ"))
                .isInstanceOf(LegacyDataException.class).hasMessageContaining("ZZZ");
    }

    @Test
    void parsesIntegers() {
        assertThat(LegacyValueParser.integer("f", " 745 ")).isEqualTo(745);
        assertThat(LegacyValueParser.integer("f", "")).isNull();
        assertThatThrownBy(() -> LegacyValueParser.integer("f", "7.5")).isInstanceOf(LegacyDataException.class);
    }
}
