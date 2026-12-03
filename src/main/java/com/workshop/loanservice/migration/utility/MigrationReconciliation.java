package com.workshop.loanservice.migration.utility;

import com.workshop.loanservice.migration.utility.LegacyToModernMigrationService.TableSpec;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.workshop.loanservice.migration.utility.LegacyToModernMigrationService.BORROWERS;
import static com.workshop.loanservice.migration.utility.LegacyToModernMigrationService.LOANS;
import static com.workshop.loanservice.migration.utility.LegacyToModernMigrationService.PAYMENTS;

/**
 * Integrity checks I1 to I11, DQ1 and the KL9 stop checks (section 7.5 and the I-table). The modern side is
 * read with the SQL in {@code migration/sql/reconciliation.sql}; the legacy side is read again and mapped again,
 * independently of what the migration wrote.
 */
public class MigrationReconciliation {

    static final Set<String> APPROVED_CATEGORIES = Set.of("DUPLICATE", "INCOMPLETE_INACTIVE", "OBSOLETE");
    static final Set<String> NON_OPERATIONAL_LOAN_CODES = Set.of("CLO");
    static final Map<String, List<String>> AMOUNTS = Map.of(
            "borrowers", List.of("annual_income"),
            "loan_products", List.of("min_amount", "max_amount"),
            "loan_accounts", List.of("original_amount", "current_balance", "interest_rate", "monthly_payment",
                    "escrow_balance", "ltv_percent", "appraised_value"),
            "payments", List.of("total_amount", "principal_amount", "interest_amount", "escrow_amount", "late_fee"));
    static final Map<String, List<String>> CODES = Map.of(
            "borrowers", List.of("status"),
            "loan_products", List.of("is_active"),
            "loan_accounts", List.of("status"),
            "payments", List.of("type", "status"));
    private static final Pattern DERIVABLE = Pattern.compile("PMT-(\\d{1,18})");

    private final JdbcTemplate legacyJdbc;
    private final JdbcTemplate modernJdbc;
    private final LegacyToModernMigrationService service;
    private final DataQualityRules dataQuality;
    private final Map<String, String> queries;

    public MigrationReconciliation(JdbcTemplate legacyJdbc, JdbcTemplate modernJdbc,
                                   LegacyToModernMigrationService service, DataQualityRules dataQuality) {
        this.legacyJdbc = legacyJdbc;
        this.modernJdbc = modernJdbc;
        this.service = service;
        this.dataQuality = dataQuality;
        this.queries = loadQueries();
    }

    /** Every check that runs inside the migration transaction. Stores the legacy data-quality findings in the run. */
    public List<CheckResult> beforeCommit(MigrationRun run, Map<String, Object> legacyBefore) {
        Map<String, List<Map<String, Object>>> legacy = new LinkedHashMap<>();
        Map<String, Map<String, Map<String, Object>>> expected = new LinkedHashMap<>();
        Map<String, Map<String, Map<String, Object>>> actual = new LinkedHashMap<>();
        List<String> mappingFailures = new ArrayList<>();
        for (TableSpec table : LegacyToModernMigrationService.TABLES) {
            List<Map<String, Object>> rows = legacyJdbc.queryForList("SELECT * FROM LEGACY." + table.legacy() + " ORDER BY _ROWID_");
            legacy.put(table.legacy(), rows);
            Map<String, Map<String, Object>> modernRows = new LinkedHashMap<>();
            for (Map<String, Object> row : modernJdbc.queryForList(queries.get("i6-" + table.modern()))) {
                Map<String, Object> normalized = normalize(row);
                modernRows.put((String) normalized.get(table.modernKey()), normalized);
            }
            actual.put(table.modern(), modernRows);
            expected.put(table.modern(), expectedRows(table, rows, modernRows.keySet(), mappingFailures));
        }

        List<CheckResult> results = new ArrayList<>();
        results.add(recordTypeStopCheck(legacy.get(BORROWERS)));
        results.add(copiedNameStopCheck(legacy.get(BORROWERS), legacy.get(LOANS)));
        results.add(rowCounts(run, legacy));
        results.add(amountTotals(expected));
        results.add(codeCounts(expected));
        results.add(CheckResult.of("I4", "No missing references in MODERN", missingReferences()));
        results.add(CheckResult.of("I5", "No empty required business fields",
                modernJdbc.queryForList(queries.get("i5-blank-required")).stream()
                        .map(r -> r.get("TABLE_NAME") + ":" + r.get("NATURAL_KEY")).toList()));
        results.add(fieldByField(expected, actual, mappingFailures));
        results.add(rejections(run, legacy));
        results.add(legacyUnchanged(legacyBefore));
        results.add(paymentIds(run, actual.get("payments")));
        results.add(CheckResult.of("I11", "Each modern row points to the same parent as in LEGACY",
                modernJdbc.queryForList(queries.get("i11-wrong-parent")).stream()
                        .map(r -> r.get("TABLE_NAME") + ":" + r.get("NATURAL_KEY") + " " + r.get("PROBLEM")).toList()));
        results.add(noNewDataQualityIssues(run, expected, actual, legacy));
        return results;
    }

    /** I9, after commit and the identity restart. */
    public CheckResult identities() {
        List<String> failures = new ArrayList<>();
        List<Map<String, Object>> rows = modernJdbc.queryForList(queries.get("i9-identity"));
        if (rows.size() != 4) {
            failures.add("expected 4 identity columns, found " + rows.size());
        }
        for (Map<String, Object> row : rows) {
            long next = ((Number) row.get("NEXT_ID")).longValue();
            long max = ((Number) row.get("MAX_ID")).longValue();
            if (next <= max) {
                failures.add(row.get("TABLE_NAME") + ": next id " + next + " <= highest id " + max);
            }
        }
        return CheckResult.of("I9", "Each table's next generated id is above its highest id", failures);
    }

    public boolean operational(Rejection rejection, Map<String, List<Map<String, Object>>> legacy) {
        List<Map<String, Object>> loans = legacy.getOrDefault(LOANS, List.of());
        return switch (rejection.table()) {
            case LOANS -> loans.stream().filter(l -> id(l, "LN_ACCT_NBR").equals(rejection.legacyKey()))
                    .anyMatch(MigrationReconciliation::operationalLoan);
            case PAYMENTS -> legacy.getOrDefault(PAYMENTS, List.of()).stream()
                    .filter(p -> id(p, "PMT_SEQ_NBR").equals(rejection.legacyKey()))
                    .map(p -> id(p, "LN_ACCT_NBR"))
                    .anyMatch(loan -> loans.stream().filter(l -> id(l, "LN_ACCT_NBR").equals(loan))
                            .anyMatch(MigrationReconciliation::operationalLoan));
            case BORROWERS -> loans.stream().filter(l -> id(l, "BORR_ID").equals(rejection.legacyKey()))
                    .anyMatch(MigrationReconciliation::operationalLoan);
            default -> loans.stream().filter(l -> id(l, "PROD_CD").equals(rejection.legacyKey()))
                    .anyMatch(MigrationReconciliation::operationalLoan);
        };
    }

    // ---------------------------------------------------------------- checks

    private CheckResult recordTypeStopCheck(List<Map<String, Object>> borrowers) {
        List<String> failures = borrowers.stream()
                .filter(b -> !"PRI".equals(key(b, "BORR_REC_TYP")))
                .map(b -> id(b, "BORR_ID") + " BORR_REC_TYP=" + b.get("BORR_REC_TYP"))
                .toList();
        return CheckResult.of("KL9-REC-TYPE", "Stop check: every BORR_REC_TYP is PRI (the column is dropped)", failures);
    }

    private CheckResult copiedNameStopCheck(List<Map<String, Object>> borrowers, List<Map<String, Object>> loans) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        borrowers.forEach(b -> byId.putIfAbsent(id(b, "BORR_ID"), b));
        List<String> failures = new ArrayList<>();
        for (Map<String, Object> loan : loans) {
            Map<String, Object> master = byId.get(id(loan, "BORR_ID"));
            if (master != null && (!Objects.equals(master.get("BORR_FST_NM"), loan.get("BORR_FST_NM"))
                    || !Objects.equals(master.get("BORR_LST_NM"), loan.get("BORR_LST_NM")))) {
                failures.add(id(loan, "LN_ACCT_NBR") + " copied name differs from " + id(loan, "BORR_ID"));
            }
        }
        return CheckResult.of("D4-COPIED-NAMES", "Stop check: copied loan borrower names equal the borrower master", failures);
    }

    private CheckResult rowCounts(MigrationRun run, Map<String, List<Map<String, Object>>> legacy) {
        Map<String, Long> modern = new LinkedHashMap<>();
        modernJdbc.queryForList(queries.get("i1-modern-counts"))
                .forEach(r -> modern.put((String) r.get("TABLE_NAME"), ((Number) r.get("ROW_COUNT")).longValue()));
        List<String> failures = new ArrayList<>();
        for (TableSpec table : LegacyToModernMigrationService.TABLES) {
            long legacyCount = legacy.get(table.legacy()).size();
            long rejected = run.rejectedCount(table.legacy());
            long modernCount = modern.getOrDefault(table.modern(), 0L);
            if (legacyCount - rejected != modernCount) {
                failures.add(table.modern() + ": legacy " + legacyCount + " - rejected " + rejected + " != modern " + modernCount);
            }
        }
        return CheckResult.of("I1", "Row counts: legacy - rejected = modern", failures);
    }

    private CheckResult amountTotals(Map<String, Map<String, Map<String, Object>>> expected) {
        Map<String, BigDecimal> modern = new LinkedHashMap<>();
        modernJdbc.queryForList(queries.get("i2-modern-totals"))
                .forEach(r -> modern.put((String) r.get("AMOUNT_COLUMN"), (BigDecimal) r.get("TOTAL")));
        List<String> failures = new ArrayList<>();
        AMOUNTS.forEach((table, columns) -> columns.forEach(column -> {
            BigDecimal legacyTotal = expected.get(table).values().stream()
                    .map(r -> (BigDecimal) r.get(column)).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal modernTotal = modern.getOrDefault(table + "." + column, BigDecimal.ZERO);
            if (legacyTotal.compareTo(modernTotal) != 0) {
                failures.add(table + "." + column + ": legacy " + legacyTotal.toPlainString() + " != modern " + modernTotal.toPlainString());
            }
        }));
        return CheckResult.of("I2", "Amount totals: parsed legacy = modern", failures);
    }

    private CheckResult codeCounts(Map<String, Map<String, Map<String, Object>>> expected) {
        Map<String, Long> modern = new TreeMap<>();
        modernJdbc.queryForList(queries.get("i3-modern-code-counts")).forEach(r -> modern.put(
                r.get("CODE_COLUMN") + "=" + Objects.toString(r.get("CODE_VALUE"), "NULL").toUpperCase(Locale.ROOT),
                ((Number) r.get("ROW_COUNT")).longValue()));
        Map<String, Long> legacy = new TreeMap<>();
        CODES.forEach((table, columns) -> columns.forEach(column -> expected.get(table).values().forEach(r ->
                legacy.merge(table + "." + column + "=" + Objects.toString(r.get(column), "NULL").toUpperCase(Locale.ROOT),
                        1L, Long::sum))));
        List<String> failures = new ArrayList<>();
        Set<String> keys = new HashSet<>(modern.keySet());
        keys.addAll(legacy.keySet());
        keys.stream().sorted().forEach(k -> {
            if (!Objects.equals(modern.get(k), legacy.get(k))) {
                failures.add(k + ": legacy " + legacy.getOrDefault(k, 0L) + " != modern " + modern.getOrDefault(k, 0L));
            }
        });
        return CheckResult.of("I3", "Status and type counts: legacy codes = mapped modern values", failures);
    }

    private List<String> missingReferences() {
        return modernJdbc.queryForList(queries.get("i4-missing-references")).stream()
                .filter(r -> ((Number) r.get("MISSING")).longValue() > 0)
                .map(r -> r.get("REFERENCE") + ": " + r.get("MISSING") + " missing").toList();
    }

    private CheckResult fieldByField(Map<String, Map<String, Map<String, Object>>> expected,
                                     Map<String, Map<String, Map<String, Object>>> actual, List<String> mappingFailures) {
        List<String> failures = new ArrayList<>(mappingFailures);
        expected.forEach((table, rows) -> {
            Map<String, Map<String, Object>> modernRows = actual.get(table);
            modernRows.keySet().stream().filter(k -> !rows.containsKey(k))
                    .forEach(k -> failures.add(table + ":" + k + " has no matching legacy row"));
            rows.forEach((key, row) -> row.forEach((column, value) -> {
                Object stored = modernRows.get(key).get(column);
                if (!Objects.equals(normalizeValue(value), stored)) {
                    failures.add(table + ":" + key + "." + column + " expected " + value + " but stored " + stored);
                }
            }));
        });
        return CheckResult.of("I6", "Field by field: every migrated record equals its mapped legacy values", failures);
    }

    private CheckResult rejections(MigrationRun run, Map<String, List<Map<String, Object>>> legacy) {
        List<String> failures = new ArrayList<>();
        for (Rejection rejection : run.rejections()) {
            MigrationRun.Approval approval = run.approval(rejection.table(), rejection.legacyKey());
            String label = rejection.table() + ":" + rejection.legacyKey() + " " + rejection.change() + " " + rejection.reasons();
            if (operational(rejection, legacy)) {
                failures.add(label + " is an operational record");
            } else if (approval == null || !APPROVED_CATEGORIES.contains(approval.category())) {
                failures.add(label + " has no approved reason category");
            }
        }
        return CheckResult.of("I7", "Zero unexplained rejections; no operational record rejected (R4)", failures);
    }

    private CheckResult legacyUnchanged(Map<String, Object> before) {
        Map<String, Object> now = LegacySnapshot.take(legacyJdbc);
        List<String> failures = new ArrayList<>();
        if (before == null) {
            failures.add("no legacy snapshot taken before the run");
        } else {
            now.forEach((table, summary) -> {
                if (!summary.equals(before.get(table))) {
                    failures.add(table + " changed: before " + before.get(table) + " now " + summary);
                }
            });
        }
        return CheckResult.of("I8", "LEGACY unchanged: counts, totals and row hashes equal the pre-run snapshot", failures);
    }

    private CheckResult paymentIds(MigrationRun run, Map<String, Map<String, Object>> payments) {
        List<String> failures = new ArrayList<>();
        run.insertedPaymentIds().forEach((paymentId, id) -> {
            Map<String, Object> stored = payments.get(paymentId);
            if (stored == null) {
                failures.add(paymentId + " not found in MODERN");
                return;
            }
            long storedId = ((Number) stored.get("id")).longValue();
            Matcher matcher = DERIVABLE.matcher(paymentId);
            boolean derivedMatches = matcher.matches() && Long.parseLong(matcher.group(1)) == storedId;
            if (!derivedMatches && !run.generatedPaymentIds().containsKey(paymentId)) {
                failures.add(paymentId + " has id " + storedId + " without an ID_GENERATED line");
            }
        });
        return CheckResult.of("I10", "payment_id equals PMT_SEQ_NBR; id derived from it or logged as ID_GENERATED", failures);
    }

    private CheckResult noNewDataQualityIssues(MigrationRun run, Map<String, Map<String, Map<String, Object>>> expected,
                                               Map<String, Map<String, Map<String, Object>>> actual,
                                               Map<String, List<Map<String, Object>>> legacy) {
        List<DataQualityRules.Finding> before = dataQuality.evaluate(
                new ArrayList<>(expected.get("payments").values()), new ArrayList<>(expected.get("loan_accounts").values()));
        List<DataQualityRules.Finding> after = dataQuality.evaluate(
                new ArrayList<>(actual.get("payments").values()), new ArrayList<>(actual.get("loan_accounts").values()));
        Map<String, String> phones = new LinkedHashMap<>();
        legacy.get(BORROWERS).forEach(b -> phones.putIfAbsent(id(b, "BORR_ID"), key(b, "BORR_PH_NBR")));
        run.dataQuality().clear();
        run.dataQuality().addAll(before);
        run.dataQuality().addAll(dataQuality.sourceOnly(legacy.get(LOANS), phones));
        List<String> failures = new ArrayList<>();
        after.stream().filter(f -> !before.contains(f)).forEach(f -> failures.add("new after migration: " + f));
        before.stream().filter(f -> !after.contains(f)).forEach(f -> failures.add("missing after migration: " + f));
        return CheckResult.of("DQ1", "Data-quality findings identical before and after the migration", failures);
    }

    // ---------------------------------------------------------------- helpers

    private Map<String, Map<String, Object>> expectedRows(TableSpec table, List<Map<String, Object>> rows,
                                                         Set<String> modernKeys, List<String> mappingFailures) {
        Map<String, Map<String, Object>> expected = new LinkedHashMap<>();
        for (Map<String, Object> row : LegacyToModernMigrationService.ordered(rows, table.legacyKey())) {
            RowContext ctx = service.context(table.legacy(), row);
            Map<String, Object> mapped = service.mapping(table.legacy()).apply(ctx);
            String key = ctx.key();
            if (key == null || expected.containsKey(key) || !modernKeys.contains(key)) {
                continue;
            }
            if (ctx.hasErrors()) {
                mappingFailures.add(table.modern() + ":" + key + " is in MODERN but its legacy row is invalid " + ctx.reasons());
                continue;
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            mapped.forEach((column, value) -> normalized.put(column, normalizeValue(value)));
            expected.put(key, normalized);
        }
        return expected;
    }

    private static Map<String, Object> normalize(Map<String, Object> row) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        row.forEach((column, value) -> normalized.put(column.toLowerCase(Locale.ROOT), normalizeValue(value)));
        return normalized;
    }

    static Object normalizeValue(Object value) {
        if (value instanceof Date date) {
            return date.toLocalDate();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (value instanceof Enum<?> e) {
            return e.name();
        }
        return value;
    }

    private static boolean operationalLoan(Map<String, Object> loan) {
        return !NON_OPERATIONAL_LOAN_CODES.contains(key(loan, "LN_STAT_CD"));
    }

    /** A natural key or a reference to one, exactly as stored (C16). */
    private static String id(Map<String, Object> row, String column) {
        return Objects.toString(row.get(column), "");
    }

    private static String key(Map<String, Object> row, String column) {
        return LegacyToModernMigrationService.trimmed(row.get(column));
    }

    static Map<String, String> loadQueries() {
        String sql;
        try {
            sql = new ClassPathResource("migration/sql/reconciliation.sql").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> queries = new LinkedHashMap<>();
        String name = null;
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\\n")) {
            if (line.startsWith("-- name: ")) {
                if (name != null) {
                    queries.put(name, clean(current));
                }
                name = line.substring("-- name: ".length()).strip();
                current.setLength(0);
            } else if (name != null && !line.startsWith("--")) {
                current.append(line).append('\n');
            }
        }
        if (name != null) {
            queries.put(name, clean(current));
        }
        return queries;
    }

    private static String clean(StringBuilder sql) {
        String text = sql.toString().strip();
        return text.endsWith(";") ? text.substring(0, text.length() - 1) : text;
    }
}
