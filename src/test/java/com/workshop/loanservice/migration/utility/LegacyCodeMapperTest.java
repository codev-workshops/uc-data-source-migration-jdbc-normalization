package com.workshop.loanservice.migration.utility;

import com.workshop.loanservice.entity.BorrowerStatus;
import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every code from column_mappings.md, and rejection of anything else (D3). */
class LegacyCodeMapperTest {

    private final LegacyCodeMapper codes = new LegacyCodeMapper();

    @Test
    void everyDocumentedCode() {
        assertThat(codes.borrowerStatus("ACT")).isEqualTo(BorrowerStatus.ACTIVE);
        assertThat(codes.borrowerStatus("INA")).isEqualTo(BorrowerStatus.INACTIVE);
        assertThat(codes.loanStatus("ACT")).isEqualTo(LoanStatus.ACTIVE);
        assertThat(codes.loanStatus("CLO")).isEqualTo(LoanStatus.CLOSED);
        assertThat(codes.loanStatus("DFT")).isEqualTo(LoanStatus.DEFAULT);
        assertThat(codes.loanStatus("FRB")).isEqualTo(LoanStatus.FORBEARANCE);
        assertThat(codes.paymentType("REG")).isEqualTo(PaymentType.REGULAR);
        assertThat(codes.paymentType("EXT")).isEqualTo(PaymentType.EXTRA);
        assertThat(codes.paymentType("PRT")).isEqualTo(PaymentType.PARTIAL);
        assertThat(codes.paymentType("PRE")).isEqualTo(PaymentType.PREPAYMENT);
        assertThat(codes.paymentStatus("PST")).isEqualTo(PaymentStatus.POSTED);
        assertThat(codes.paymentStatus("REV")).isEqualTo(PaymentStatus.REVERSED);
        assertThat(codes.paymentStatus("NSF")).isEqualTo(PaymentStatus.NSF);
        assertThat(codes.paymentStatus("PND")).isEqualTo(PaymentStatus.PENDING);
        assertThat(codes.productActive("ACT")).isTrue();
        assertThat(codes.productActive("INA")).isFalse();
        assertThat(codes.rateType("FIXED")).isEqualTo("FIXED");
        assertThat(codes.rateType("VARIABLE")).isEqualTo("VARIABLE");
        assertThat(codes.propertyType("SFR")).isEqualTo("Single Family Residence");
        assertThat(codes.propertyType("CND")).isEqualTo("Condominium");
        assertThat(codes.propertyType("MFR")).isEqualTo("Multi-Family Residence");
        assertThat(codes.propertyType("TWN")).isEqualTo("Townhouse");
    }

    @Test
    void unknownCodesAreRejectedNeverDefaulted() {
        for (Runnable call : new Runnable[] {() -> codes.borrowerStatus("XXX"), () -> codes.loanStatus("act"),
                () -> codes.paymentType("Regular"), () -> codes.paymentStatus("POSTED"), () -> codes.productActive("Y"),
                () -> codes.rateType("HYBRID"), () -> codes.propertyType("Unknown")}) {
            assertThatThrownBy(call::run).isInstanceOf(InvalidLegacyValueException.class).extracting("reason").isEqualTo("UNKNOWN_CODE");
        }
    }
}
