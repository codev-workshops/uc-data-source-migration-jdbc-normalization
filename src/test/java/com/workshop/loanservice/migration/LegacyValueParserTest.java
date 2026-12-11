package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.BorrowerStatus;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.entity.modern.PropertyType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyValueParserTest {

    @ParameterizedTest
    @CsvSource({"02/15/2019, 2019-02-15", "12/31/1999, 1999-12-31", "' 01/05/2020 ', 2020-01-05",
            "02/29/2020, 2020-02-29"})
    void parsesMmDdYyyyDates(String raw, LocalDate expected) {
        assertThat(LegacyValueParser.parseDate(raw)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"02/30/2020", "02/29/2019", "13/01/2020", "00/10/2020", "2020-01-01", "1/5/2020",
            "01/05/20", "abc", "01-05-2020"})
    void rejectsMalformedDates(String raw) {
        assertThatThrownBy(() -> LegacyValueParser.parseDate(raw))
                .isInstanceOf(MalformedValueException.class)
                .hasMessageContaining("MM/DD/YYYY");
    }

    @ParameterizedTest
    @CsvSource({"'285,000', 285000", "'1,487.02', 1487.02", "0.00, 0.00", "-12.50, -12.50",
            "1234567.89, 1234567.89", "' 47.50 ', 47.50", "'9,999,999,999.99', 9999999999.99"})
    void stripsCommasFromAmounts(String raw, BigDecimal expected) {
        assertThat(LegacyValueParser.parseAmount(raw, 12, 2)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"12,34", "1,2345.00", "$100", "1.2.3", "abc", "1,000.", "12 345", ",100"})
    void rejectsMalformedAmounts(String raw) {
        assertThatThrownBy(() -> LegacyValueParser.parseAmount(raw, 12, 2))
                .isInstanceOf(MalformedValueException.class);
    }

    @Test
    void acceptsExtraTrailingZerosThatStoreExactly() {
        assertThat(LegacyValueParser.parseDecimal("4.7500", 5, 3)).isEqualByComparingTo("4.750").hasScaleOf(3);
        assertThat(LegacyValueParser.parseAmount("1,487.020", 10, 2)).isEqualTo(new BigDecimal("1487.02"));
        assertThatThrownBy(() -> LegacyValueParser.parseDecimal("4.7505", 5, 3))
                .isInstanceOf(MalformedValueException.class).hasMessageContaining("decimal places");
    }

    @Test
    void rejectsAmountsThatDoNotFitTheTargetColumn() {
        assertThatThrownBy(() -> LegacyValueParser.parseAmount("1.234", 10, 2))
                .isInstanceOf(MalformedValueException.class).hasMessageContaining("decimal places");
        assertThatThrownBy(() -> LegacyValueParser.parseAmount("123,456,789,012.00", 12, 2))
                .isInstanceOf(MalformedValueException.class).hasMessageContaining("too large");
    }

    @Test
    void parsesPlainDecimals() {
        assertThat(LegacyValueParser.parseDecimal("4.750", 5, 3)).isEqualTo(new BigDecimal("4.750"));
        assertThat(LegacyValueParser.parseDecimal("99.999", 5, 3)).isEqualTo(new BigDecimal("99.999"));
        assertThat(LegacyValueParser.parseDecimal(" 78.50 ", 5, 2)).isEqualTo(new BigDecimal("78.50"));
        assertThatThrownBy(() -> LegacyValueParser.parseDecimal("4.7505", 5, 3))
                .isInstanceOf(MalformedValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.parseDecimal("100.000", 5, 3))
                .isInstanceOf(MalformedValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.parseDecimal("1,000", 5, 2))
                .isInstanceOf(MalformedValueException.class);
    }

    @Test
    void parsesIntegers() {
        assertThat(LegacyValueParser.parseInteger("360")).isEqualTo(360);
        assertThat(LegacyValueParser.parseInteger(" -1 ")).isEqualTo(-1);
        assertThatThrownBy(() -> LegacyValueParser.parseInteger("1.5")).isInstanceOf(MalformedValueException.class);
        assertThatThrownBy(() -> LegacyValueParser.parseInteger("99999999999"))
                .isInstanceOf(MalformedValueException.class).hasMessageContaining("range");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void blankValuesBecomeNull(String raw) {
        Stream.<Function<String, Object>>of(LegacyValueParser::parseDate, v -> LegacyValueParser.parseAmount(v, 12, 2),
                        v -> LegacyValueParser.parseDecimal(v, 5, 3), LegacyValueParser::parseInteger,
                        LegacyValueParser::borrowerStatus, LegacyValueParser::loanStatus,
                        LegacyValueParser::propertyType, LegacyValueParser::paymentType,
                        LegacyValueParser::paymentStatus, LegacyValueParser::productActive,
                        LegacyValueParser::productType, LegacyValueParser::rateType)
                .forEach(parser -> assertThat(parser.apply(raw)).isNull());
        assertThat(LegacyValueParser.isBlank(raw)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"ACT, ACTIVE", "INA, INACTIVE"})
    void expandsBorrowerStatus(String code, BorrowerStatus expected) {
        assertThat(LegacyValueParser.borrowerStatus(code)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"ACT, ACTIVE", "CLO, CLOSED", "DFT, DEFAULT", "FRB, FORBEARANCE", "' ACT ', ACTIVE"})
    void expandsLoanStatus(String code, LoanStatus expected) {
        assertThat(LegacyValueParser.loanStatus(code)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"SFR, SINGLE_FAMILY", "CND, CONDOMINIUM", "MFR, MULTI_FAMILY", "TWN, TOWNHOUSE"})
    void expandsPropertyType(String code, PropertyType expected) {
        assertThat(LegacyValueParser.propertyType(code)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"REG, REGULAR", "EXT, EXTRA", "PRT, PARTIAL", "PRE, PREPAYMENT"})
    void expandsPaymentType(String code, PaymentType expected) {
        assertThat(LegacyValueParser.paymentType(code)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"PST, POSTED", "REV, REVERSED", "NSF, NSF", "PND, PENDING"})
    void expandsPaymentStatus(String code, PaymentStatus expected) {
        assertThat(LegacyValueParser.paymentStatus(code)).isEqualTo(expected);
    }

    @Test
    void expandsProductStatusAndValidatesProductCodes() {
        assertThat(LegacyValueParser.productActive("ACT")).isTrue();
        assertThat(LegacyValueParser.productActive("INA")).isFalse();
        assertThat(Stream.of("FXD", "ARM", "FHA", "VA").map(LegacyValueParser::productType))
                .containsExactly("FXD", "ARM", "FHA", "VA");
        assertThat(LegacyValueParser.rateType(" VARIABLE ")).isEqualTo("VARIABLE");
        assertThat(LegacyValueParser.rateType("FIXED")).isEqualTo("FIXED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"XYZ", "act", "A C T"})
    void rejectsUnknownCodes(String code) {
        Stream.<Function<String, Object>>of(LegacyValueParser::borrowerStatus, LegacyValueParser::loanStatus,
                        LegacyValueParser::propertyType, LegacyValueParser::paymentType,
                        LegacyValueParser::paymentStatus, LegacyValueParser::productActive,
                        LegacyValueParser::productType, LegacyValueParser::rateType)
                .forEach(parser -> assertThatThrownBy(() -> parser.apply(code))
                        .isInstanceOf(MalformedValueException.class)
                        .hasMessageContaining("unknown code"));
    }

    @ParameterizedTest
    @EnumSource(LoanStatus.class)
    void loanStatusCodesRoundTrip(LoanStatus status) {
        assertThat(LegacyValueParser.loanStatus(LegacyValueParser.legacyCodeOf(status))).isEqualTo(status);
    }

    @Test
    void allCodesRoundTrip() {
        for (BorrowerStatus s : BorrowerStatus.values()) {
            assertThat(LegacyValueParser.borrowerStatus(LegacyValueParser.legacyCodeOf(s))).isEqualTo(s);
        }
        for (PropertyType t : PropertyType.values()) {
            assertThat(LegacyValueParser.propertyType(LegacyValueParser.legacyCodeOf(t))).isEqualTo(t);
        }
        for (PaymentType t : PaymentType.values()) {
            assertThat(LegacyValueParser.paymentType(LegacyValueParser.legacyCodeOf(t))).isEqualTo(t);
        }
        for (PaymentStatus s : PaymentStatus.values()) {
            assertThat(LegacyValueParser.paymentStatus(LegacyValueParser.legacyCodeOf(s))).isEqualTo(s);
        }
        assertThat(LegacyValueParser.legacyCodeOf(null)).isNull();
        assertThat(LegacyValueParser.legacyProductStatusOf(true)).isEqualTo("ACT");
        assertThat(LegacyValueParser.legacyProductStatusOf(false)).isEqualTo("INA");
        assertThat(LegacyValueParser.legacyProductStatusOf(null)).isNull();
    }
}
