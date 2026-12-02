package com.workshop.loanservice.migration.utility;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Data-quality rules (DQ1). They run on the parsed legacy values and on the stored modern values; the findings
 * must be identical. Problems are reported as {@code DATA_QUALITY}, never corrected.
 */
public class DataQualityRules {

    public static final String SOURCE_ONLY_RULE = "DQ-B1";

    public record Finding(String rule, String table, String key, String detail) {
    }

    /** Payment and loan values keyed by modern column names, as produced by the mapping or read from MODERN. */
    public List<Finding> evaluate(List<Map<String, Object>> payments, List<Map<String, Object>> loans) {
        List<Finding> findings = new ArrayList<>();
        for (Map<String, Object> p : payments) {
            String key = (String) p.get("payment_id");
            BigDecimal total = (BigDecimal) p.get("total_amount");
            BigDecimal parts = nz(p.get("principal_amount")).add(nz(p.get("interest_amount"))).add(nz(p.get("escrow_amount")));
            BigDecimal lateFee = nz(p.get("late_fee"));
            if (total != null && parts.compareTo(total) != 0) {
                findings.add(new Finding("DQ-P1", "CDW_PMT_HIST", key,
                        "principal+interest+escrow=" + parts.toPlainString() + " total=" + total.toPlainString()));
            }
            if (total != null && lateFee.signum() > 0 && parts.add(lateFee).compareTo(total) != 0) {
                findings.add(new Finding("DQ-P2", "CDW_PMT_HIST", key,
                        "late_fee=" + lateFee.toPlainString() + " not in total=" + total.toPlainString()));
            }
            LocalDate paid = (LocalDate) p.get("payment_date");
            LocalDate received = (LocalDate) p.get("received_date");
            if (paid != null && received != null && received.isAfter(paid)) {
                findings.add(new Finding("DQ-P3", "CDW_PMT_HIST", key, "received_date=" + received + " after payment_date=" + paid));
            }
        }
        for (Map<String, Object> l : loans) {
            Integer days = (Integer) l.get("delinquency_days");
            if ("ACTIVE".equals(Objects.toString(l.get("status"), null)) && days != null && days > 0) {
                findings.add(new Finding("DQ-L1", "CDW_LN_ACCT", (String) l.get("account_number"),
                        "delinquency_days=" + days + " on an ACTIVE loan"));
            }
        }
        return findings;
    }

    /** DQ-B1, source only: the dropped {@code BORR_SSN_LST4} equals the last 4 digits of the borrower's phone. */
    public List<Finding> sourceOnly(List<Map<String, Object>> legacyLoans, Map<String, String> phoneByBorrower) {
        List<Finding> findings = new ArrayList<>();
        for (Map<String, Object> loan : legacyLoans) {
            String last4 = Objects.toString(loan.get("BORR_SSN_LST4"), "").strip();
            String phone = phoneByBorrower.getOrDefault(Objects.toString(loan.get("BORR_ID"), "").strip(), "");
            String digits = phone.replaceAll("\\D", "");
            if (!last4.isEmpty() && digits.length() >= 4 && digits.endsWith(last4)) {
                findings.add(new Finding(SOURCE_ONLY_RULE, "CDW_LN_ACCT", Objects.toString(loan.get("LN_ACCT_NBR"), "").strip(),
                        "BORR_SSN_LST4 equals the phone suffix"));
            }
        }
        return findings;
    }

    private static BigDecimal nz(Object value) {
        return value == null ? BigDecimal.ZERO : (BigDecimal) value;
    }
}
