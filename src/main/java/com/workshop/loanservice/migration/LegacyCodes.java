package com.workshop.loanservice.migration;

import java.util.Map;

/**
 * Legacy code expansions from data/mappings/column_mappings.md.
 */
public final class LegacyCodes {

    public static final Map<String, String> BORROWER_STATUS = Map.of(
            "ACT", "ACTIVE",
            "INA", "INACTIVE");

    public static final Map<String, String> LOAN_STATUS = Map.of(
            "ACT", "ACTIVE",
            "CLO", "CLOSED",
            "DFT", "DEFAULT",
            "FRB", "FORBEARANCE");

    public static final Map<String, String> PROPERTY_TYPE = Map.of(
            "SFR", "Single Family",
            "CND", "Condominium",
            "MFR", "Multi-Family",
            "TWN", "Townhouse");

    public static final Map<String, String> PAYMENT_TYPE = Map.of(
            "REG", "REGULAR",
            "EXT", "EXTRA",
            "PRT", "PARTIAL",
            "PRE", "PREPAYMENT");

    public static final Map<String, String> PAYMENT_STATUS = Map.of(
            "PST", "POSTED",
            "REV", "REVERSED",
            "NSF", "NSF",
            "PND", "PENDING");

    private LegacyCodes() {
    }
}
