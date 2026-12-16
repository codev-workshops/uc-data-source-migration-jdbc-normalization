package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    @Test
    void strictAmountParsesCommasAndNeverFabricatesZero() {
        assertThat(LegacyValueParser.parseAmountStrict("285,000", "LN_ORIG_AMT", true))
                .isEqualTo(new BigDecimal("285000.00"));
        assertThat(LegacyValueParser.parseAmountStrict("1,487.02", "LN_PMT_AMT", true))
                .isEqualTo(new BigDecimal("1487.02"));
        assertThat(LegacyValueParser.parseAmountStrict(".50", "PMT_LATE_FEE", false))
                .isEqualTo(new BigDecimal("0.50"));
        assertThat(LegacyValueParser.parseAmountStrict("50.", "PMT_LATE_FEE", false))
                .isEqualTo(new BigDecimal("50.00"));
        assertThat(LegacyValueParser.parseAmountStrict("", "BORR_ANN_INCM", false)).isNull();
        assertThat(LegacyValueParser.parseAmountStrict(null, "BORR_ANN_INCM", false)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.parseAmountStrict("   ", "LN_ORIG_AMT", true))
                .isInstanceOf(LegacyParseException.class)
                .hasMessageContaining("blank");
        assertThatThrownBy(() -> LegacyValueParser.parseAmountStrict("abc", "LN_ORIG_AMT", false))
                .isInstanceOf(LegacyParseException.class)
                .hasMessageContaining("Malformed amount");
        assertThatThrownBy(() -> LegacyValueParser.parseAmountStrict("1,23", "LN_ORIG_AMT", true))
                .isInstanceOf(LegacyParseException.class)
                .hasMessageContaining("Malformed amount");
        assertThatThrownBy(() -> LegacyValueParser.parseAmountStrict("1,,000", "LN_ORIG_AMT", true))
                .isInstanceOf(LegacyParseException.class)
                .hasMessageContaining("Malformed amount");
        assertThatThrownBy(() -> LegacyValueParser.parseAmountStrict(",500", "LN_ORIG_AMT", true))
                .isInstanceOf(LegacyParseException.class)
                .hasMessageContaining("Malformed amount");
    }

    @Test
    void strictDecimalAndIntegerHandleBlankAndMalformed() {
        assertThat(LegacyValueParser.parseDecimalStrict("4.750", "LN_INT_RT", true))
                .isEqualTo(new BigDecimal("4.750"));
        assertThat(LegacyValueParser.parseDecimalStrict("", "LN_LTV_PCT", false)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.parseDecimalStrict("not-a-num", "LN_INT_RT", true))
                .isInstanceOf(LegacyParseException.class);

        assertThat(LegacyValueParser.parseIntegerStrict("745", "BORR_CRDT_SCR", false)).isEqualTo(745);
        assertThat(LegacyValueParser.parseIntegerStrict("  ", "BORR_CRDT_SCR", false)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.parseIntegerStrict("360.5", "LN_TERM_MOS", true))
                .isInstanceOf(LegacyParseException.class);
    }

    @Test
    void strictDateValidatesMmDdYyyy() {
        assertThat(LegacyValueParser.parseDateStrict("02/15/2019", "LN_ORIG_DT", true))
                .isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(LegacyValueParser.parseDateStrict(null, "LN_NXT_PMT_DT", false)).isNull();
        assertThatThrownBy(() -> LegacyValueParser.parseDateStrict("2019-02-15", "LN_ORIG_DT", true))
                .isInstanceOf(LegacyParseException.class);
        assertThatThrownBy(() -> LegacyValueParser.parseDateStrict("02/30/2019", "LN_ORIG_DT", true))
                .isInstanceOf(LegacyParseException.class);
    }

    @Test
    void strictStatusExpansionsRejectUnknownCodes() {
        assertThat(LegacyValueParser.expandLoanStatusStrict("ACT", "LN_STAT_CD")).isEqualTo("ACTIVE");
        assertThat(LegacyValueParser.expandLoanStatusStrict("FRB", "LN_STAT_CD")).isEqualTo("FORBEARANCE");
        assertThatThrownBy(() -> LegacyValueParser.expandLoanStatusStrict("XYZ", "LN_STAT_CD"))
                .isInstanceOf(LegacyParseException.class);

        assertThat(LegacyValueParser.expandPaymentTypeStrict("REG", "PMT_TYP_CD")).isEqualTo("REGULAR");
        assertThat(LegacyValueParser.expandPaymentStatusStrict("PST", "PMT_STAT_CD")).isEqualTo("POSTED");
        assertThat(LegacyValueParser.parseProductActiveStrict("ACT", "PROD_STAT_CD")).isTrue();
        assertThat(LegacyValueParser.parseProductActiveStrict("INA", "PROD_STAT_CD")).isFalse();
    }

    @Test
    void modernDtoFormattersMatchLegacyOutput() {
        assertThat(LegacyValueParser.formatLegacyDate(LocalDate.of(2019, 2, 15))).isEqualTo("02/15/2019");
        assertThat(LegacyValueParser.normalizeLoanStatusForDto("ACTIVE")).isEqualTo("Active");
        assertThat(LegacyValueParser.normalizeLoanStatusForDto("FORBEARANCE")).isEqualTo("Forbearance");
        assertThat(LegacyValueParser.normalizePaymentTypeForDto("REGULAR")).isEqualTo("Regular");
        assertThat(LegacyValueParser.normalizePaymentStatusForDto("NSF")).isEqualTo("Non-Sufficient Funds");
    }
}
