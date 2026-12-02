package com.workshop.loanservice.migration.utility;

import com.workshop.loanservice.entity.BorrowerStatus;
import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;

/**
 * Expands legacy codes exactly as {@code column_mappings.md} lists them (rule C3) and the property type labels
 * of DV4. Any other code is rejected (gate D3); nothing is defaulted.
 */
public class LegacyCodeMapper {

    public BorrowerStatus borrowerStatus(String code) {
        return switch (code) {
            case "ACT" -> BorrowerStatus.ACTIVE;
            case "INA" -> BorrowerStatus.INACTIVE;
            default -> throw unknown(code);
        };
    }

    public LoanStatus loanStatus(String code) {
        return switch (code) {
            case "ACT" -> LoanStatus.ACTIVE;
            case "CLO" -> LoanStatus.CLOSED;
            case "DFT" -> LoanStatus.DEFAULT;
            case "FRB" -> LoanStatus.FORBEARANCE;
            default -> throw unknown(code);
        };
    }

    public PaymentType paymentType(String code) {
        return switch (code) {
            case "REG" -> PaymentType.REGULAR;
            case "EXT" -> PaymentType.EXTRA;
            case "PRT" -> PaymentType.PARTIAL;
            case "PRE" -> PaymentType.PREPAYMENT;
            default -> throw unknown(code);
        };
    }

    public PaymentStatus paymentStatus(String code) {
        return switch (code) {
            case "PST" -> PaymentStatus.POSTED;
            case "REV" -> PaymentStatus.REVERSED;
            case "NSF" -> PaymentStatus.NSF;
            case "PND" -> PaymentStatus.PENDING;
            default -> throw unknown(code);
        };
    }

    public Boolean productActive(String code) {
        return switch (code) {
            case "ACT" -> Boolean.TRUE;
            case "INA" -> Boolean.FALSE;
            default -> throw unknown(code);
        };
    }

    /** Direct copy, limited to the DV5 list. */
    public String rateType(String value) {
        return switch (value) {
            case "FIXED", "VARIABLE" -> value;
            default -> throw unknown(value);
        };
    }

    /** DV4: the labels the API returns today. */
    public String propertyType(String code) {
        return switch (code) {
            case "SFR" -> "Single Family Residence";
            case "CND" -> "Condominium";
            case "MFR" -> "Multi-Family Residence";
            case "TWN" -> "Townhouse";
            default -> throw unknown(code);
        };
    }

    private static InvalidLegacyValueException unknown(String code) {
        return new InvalidLegacyValueException("UNKNOWN_CODE", "'" + code + "' is not a known code");
    }
}
