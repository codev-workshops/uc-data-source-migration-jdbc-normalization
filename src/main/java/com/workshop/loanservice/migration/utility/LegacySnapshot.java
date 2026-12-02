package com.workshop.loanservice.migration.utility;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Row counts, amount totals and a row-content hash per legacy table (I8: legacy is never changed). */
public final class LegacySnapshot {

    record Table(String name, String key, List<String> amounts) {
    }

    static final List<Table> TABLES = List.of(
            new Table("CDW_BORR_MSTR", "BORR_ID", List.of("BORR_ANN_INCM")),
            new Table("CDW_LN_PROD", "PROD_CD", List.of("PROD_MIN_AMT", "PROD_MAX_AMT")),
            new Table("CDW_LN_ACCT", "LN_ACCT_NBR",
                    List.of("LN_ORIG_AMT", "LN_CURR_BAL", "LN_PMT_AMT", "LN_ESCROW_BAL", "PROP_APRS_VAL")),
            new Table("CDW_PMT_HIST", "PMT_SEQ_NBR",
                    List.of("PMT_AMT", "PMT_PRIN_AMT", "PMT_INT_AMT", "PMT_ESCROW_AMT", "PMT_LATE_FEE")));

    private LegacySnapshot() {
    }

    public static Map<String, Object> take(JdbcTemplate legacyJdbc) {
        Map<String, Object> tables = new LinkedHashMap<>();
        for (Table table : TABLES) {
            List<Map<String, Object>> rows = legacyJdbc.queryForList(
                    "SELECT * FROM LEGACY." + table.name() + " ORDER BY " + table.key());
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("rowCount", rows.size());
            Map<String, String> totals = new LinkedHashMap<>();
            for (String column : table.amounts()) {
                BigDecimal total = BigDecimal.ZERO;
                for (Map<String, Object> row : rows) {
                    Object value = row.get(column);
                    if (value != null && !value.toString().isBlank()) {
                        try {
                            total = total.add(new BigDecimal(value.toString().replace(",", "").strip()));
                        } catch (NumberFormatException ignored) {
                            // counted by the hash; not a total
                        }
                    }
                }
                totals.put(column, total.toPlainString());
            }
            summary.put("amountTotals", totals);
            String content = rows.stream()
                    .map(row -> row.values().stream().map(v -> v == null ? "\u0000" : v.toString())
                            .collect(Collectors.joining("\u001f")))
                    .collect(Collectors.joining("\n"));
            summary.put("rowsSha256", sha256(content.getBytes(StandardCharsets.UTF_8)));
            tables.put(table.name(), summary);
        }
        return tables;
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
