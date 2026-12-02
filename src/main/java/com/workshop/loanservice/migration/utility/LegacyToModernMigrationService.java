package com.workshop.loanservice.migration.utility;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Task 2: reads {@code LEGACY} and writes {@code MODERN} with {@code JdbcTemplate}, parent first (section 4.4).
 * Every column is written explicitly (C10). Bad rows are rejected with reasons, children of rejected rows
 * follow them, and rows already in {@code MODERN} are skipped, so a second run inserts nothing.
 */
public class LegacyToModernMigrationService {

    public static final String BORROWERS = "CDW_BORR_MSTR";
    public static final String PRODUCTS = "CDW_LN_PROD";
    public static final String LOANS = "CDW_LN_ACCT";
    public static final String PAYMENTS = "CDW_PMT_HIST";

    /** Legacy table, its key column, modern table and modern natural key column, in migration order. */
    public record TableSpec(String legacy, String legacyKey, String modern, String modernKey) {
    }

    public static final List<TableSpec> TABLES = List.of(
            new TableSpec(BORROWERS, "BORR_ID", "borrowers", "external_id"),
            new TableSpec(PRODUCTS, "PROD_CD", "loan_products", "code"),
            new TableSpec(LOANS, "LN_ACCT_NBR", "loan_accounts", "account_number"),
            new TableSpec(PAYMENTS, "PMT_SEQ_NBR", "payments", "payment_id"));

    private final JdbcTemplate legacyJdbc;
    private final JdbcTemplate modernJdbc;
    private final LegacyValueParser parser;
    private final LegacyCodeMapper codes;
    private final PaymentIdAssigner paymentIds;
    private final MigrationChangeLog changeLog;

    public LegacyToModernMigrationService(JdbcTemplate legacyJdbc, JdbcTemplate modernJdbc, LegacyValueParser parser,
                                          LegacyCodeMapper codes, PaymentIdAssigner paymentIds, MigrationChangeLog changeLog) {
        this.legacyJdbc = legacyJdbc;
        this.modernJdbc = modernJdbc;
        this.parser = parser;
        this.codes = codes;
        this.paymentIds = paymentIds;
        this.changeLog = changeLog;
    }

    public void readLegacy(MigrationRun run) {
        for (TableSpec table : TABLES) {
            run.legacyRows(table.legacy(), legacyJdbc.queryForList("SELECT * FROM LEGACY." + table.legacy() + " ORDER BY _ROWID_"));
        }
    }

    /** Runs inside the caller's modern transaction. */
    public void migrate(MigrationRun run) {
        Map<String, Long> borrowers = migrateTable(run, TABLES.get(0), this::mapBorrower, (ctx, row) -> null);
        Map<String, Long> products = migrateTable(run, TABLES.get(1), this::mapProduct, (ctx, row) -> null);
        migrateTable(run, TABLES.get(2), this::mapLoan, (ctx, row) -> {
            String borrower = resolve(ctx, row, "borrower_key", "borrower_id", BORROWERS, borrowers, run, "BORR_ID", "ORPHAN_BORROWER");
            String product = resolve(ctx, row, "product_key", "product_id", PRODUCTS, products, run, "PROD_CD", "ORPHAN_PRODUCT");
            return borrower != null ? borrower : product;
        });
        migratePayments(run, existingIds(TABLES.get(2)));
    }

    // ---------------------------------------------------------------- mapping (column_mappings.md)

    public Map<String, Object> mapBorrower(RowContext c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("external_id", c.key("BORR_ID", 20));
        m.put("first_name", c.verbatim("BORR_FST_NM", 50, true));
        m.put("last_name", c.verbatim("BORR_LST_NM", 50, true));
        m.put("middle_initial", c.verbatim("BORR_MID_INIT", 1, false));
        m.put("ssn_hash", c.exact("BORR_SSN_ENCR", 100));
        m.put("date_of_birth", c.date("BORR_DOB_DT", false));
        m.put("address_line1", c.copy("BORR_ADDR_LN1", 100, false));
        m.put("address_line2", c.copy("BORR_ADDR_LN2", 100, false));
        m.put("city", c.verbatim("BORR_CTY_NM", 50, false));
        m.put("state", c.verbatim("BORR_ST_CD", 2, false));
        m.put("zip_code", c.copy("BORR_ZIP_CD", 10, false));
        m.put("phone", c.verbatim("BORR_PH_NBR", 15, false));
        m.put("email", c.verbatim("BORR_EMAIL_ADDR", 100, false));
        m.put("credit_score", c.integer("BORR_CRDT_SCR", false));
        m.put("employment_status", c.verbatim("BORR_EMP_STAT", 20, false));
        m.put("annual_income", c.decimal("BORR_ANN_INCM", 12, 2, false));
        m.put("status", c.code("BORR_STAT_CD", true, codes::borrowerStatus));
        m.put("created_at", c.timestamp("BORR_CRET_DT", false));
        m.put("updated_at", c.timestamp("BORR_UPDT_DT", false));
        c.dropped("BORR_REC_TYP");
        return m;
    }

    public Map<String, Object> mapProduct(RowContext c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", c.key("PROD_CD", 10));
        m.put("name", c.verbatim("PROD_DESC_TXT", 200, true));
        m.put("type", c.copy("PROD_TYP_CD", 5, true));
        m.put("term_months", c.integer("PROD_TERM_MOS", true));
        m.put("rate_type", c.code("PROD_RT_TYP", true, codes::rateType));
        m.put("min_amount", c.decimal("PROD_MIN_AMT", 12, 2, false));
        m.put("max_amount", c.decimal("PROD_MAX_AMT", 12, 2, false));
        m.put("is_active", c.code("PROD_STAT_CD", true, codes::productActive));
        m.put("effective_date", c.date("PROD_EFF_DT", false));
        m.put("expiration_date", c.date("PROD_EXP_DT", false));
        return m;
    }

    public Map<String, Object> mapLoan(RowContext c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("account_number", c.key("LN_ACCT_NBR", 20));
        m.put("borrower_key", c.text("BORR_ID", 20, true));
        c.lookup("BORR_ID");
        m.put("product_key", c.text("PROD_CD", 10, true));
        c.lookup("PROD_CD");
        m.put("original_amount", c.decimal("LN_ORIG_AMT", 12, 2, true));
        m.put("current_balance", c.decimal("LN_CURR_BAL", 12, 2, true));
        m.put("interest_rate", c.decimal("LN_INT_RT", 5, 3, true));
        m.put("term_months", c.integer("LN_TERM_MOS", true));
        m.put("monthly_payment", c.decimal("LN_PMT_AMT", 10, 2, true));
        m.put("origination_date", c.date("LN_ORIG_DT", true));
        m.put("maturity_date", c.date("LN_MAT_DT", true));
        m.put("first_payment_date", c.date("LN_1ST_PMT_DT", false));
        m.put("next_payment_date", c.date("LN_NXT_PMT_DT", false));
        m.put("status", c.code("LN_STAT_CD", true, codes::loanStatus));
        m.put("delinquency_days", c.integer("LN_DLQ_DAYS", false));
        m.put("escrow_balance", c.decimal("LN_ESCROW_BAL", 10, 2, false));
        m.put("ltv_percent", c.decimal("LN_LTV_PCT", 5, 2, false));
        m.put("property_address", c.verbatim("PROP_ADDR_LN1", 100, false));
        m.put("property_city", c.verbatim("PROP_CTY_NM", 50, false));
        m.put("property_state", c.verbatim("PROP_ST_CD", 2, false));
        m.put("property_zip", c.verbatim("PROP_ZIP_CD", 10, false));
        m.put("property_type", c.apiCode("PROP_TYP_CD", 30, codes::propertyType));
        m.put("appraised_value", c.decimal("PROP_APRS_VAL", 12, 2, false));
        m.put("created_at", c.timestamp("LN_CRET_DT", false));
        m.put("updated_at", c.timestamp("LN_UPDT_DT", false));
        c.dropped("BORR_FST_NM");
        c.dropped("BORR_LST_NM");
        c.dropped("BORR_SSN_LST4");
        return m;
    }

    public Map<String, Object> mapPayment(RowContext c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("payment_id", c.key("PMT_SEQ_NBR", 20));
        m.put("loan_key", c.text("LN_ACCT_NBR", 20, true));
        c.lookup("LN_ACCT_NBR");
        m.put("payment_date", c.date("PMT_DT", true));
        m.put("total_amount", c.decimal("PMT_AMT", 10, 2, true));
        m.put("principal_amount", c.decimal("PMT_PRIN_AMT", 10, 2, false));
        m.put("interest_amount", c.decimal("PMT_INT_AMT", 10, 2, false));
        m.put("escrow_amount", c.decimal("PMT_ESCROW_AMT", 10, 2, false));
        m.put("late_fee", c.decimal("PMT_LATE_FEE", 10, 2, false));
        m.put("type", c.code("PMT_TYP_CD", true, codes::paymentType));
        m.put("status", c.code("PMT_STAT_CD", true, codes::paymentStatus));
        m.put("received_date", c.date("PMT_RECV_DT", false));
        m.put("processed_date", c.date("PMT_PROC_DT", false));
        m.put("created_at", c.timestamp("PMT_CRET_DT", false));
        m.put("updated_at", c.timestamp("PMT_UPDT_DT", false));
        return m;
    }

    public Function<RowContext, Map<String, Object>> mapping(String legacyTable) {
        return switch (legacyTable) {
            case BORROWERS -> this::mapBorrower;
            case PRODUCTS -> this::mapProduct;
            case LOANS -> this::mapLoan;
            case PAYMENTS -> this::mapPayment;
            default -> throw new IllegalArgumentException(legacyTable);
        };
    }

    public RowContext context(String legacyTable, Map<String, Object> row) {
        return new RowContext(legacyTable, row, parser, codes);
    }

    /**
     * Legacy rows in processing order: legacy row order (the order the API has always listed them in, kept as
     * the modern {@code id} order), with rows whose keys only differ by padding grouped at the first one's
     * position and the exact one first, so it is the one that is kept.
     */
    public static List<Map<String, Object>> ordered(List<Map<String, Object>> rows, String keyColumn) {
        Map<String, Integer> firstPosition = new java.util.HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            firstPosition.putIfAbsent(trimmed(rows.get(i).get(keyColumn)), i);
        }
        List<Map<String, Object>> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing((Map<String, Object> r) -> firstPosition.get(trimmed(r.get(keyColumn))))
                .thenComparing(r -> Objects.equals(trimmed(r.get(keyColumn)), r.get(keyColumn)) ? 0 : 1)
                .thenComparing(r -> Objects.toString(r.get(keyColumn), "")));
        return sorted;
    }

    static String trimmed(Object value) {
        return value == null ? "" : value.toString().strip();
    }

    // ---------------------------------------------------------------- writing

    interface ForeignKeys {
        /** Replaces natural keys by IDs; returns the parent key reason when the parent was rejected. */
        String resolve(RowContext ctx, Map<String, Object> row);
    }

    private Map<String, Long> migrateTable(MigrationRun run, TableSpec table, Function<RowContext, Map<String, Object>> mapping,
                                           ForeignKeys foreignKeys) {
        Map<String, Long> ids = existingIds(table);
        Set<String> existing = new HashSet<>(ids.keySet());
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> rows = ordered(run.legacyRows(table.legacy()), table.legacyKey());
        run.setCount(table.legacy(), "read", rows.size());
        for (Map<String, Object> legacyRow : rows) {
            RowContext ctx = context(table.legacy(), legacyRow);
            Map<String, Object> row = mapping.apply(ctx);
            if (skipped(run, table, ctx, seen, existing)) {
                continue;
            }
            String parentRejected = foreignKeys.resolve(ctx, row);
            if (reject(run, ctx, parentRejected)) {
                continue;
            }
            ids.put(ctx.key(), insert(table.modern(), row, null));
            ctx.flushTo(run, changeLog);
            run.count(table.legacy(), "inserted");
        }
        return ids;
    }

    private void migratePayments(MigrationRun run, Map<String, Long> loans) {
        TableSpec table = TABLES.get(3);
        Set<String> existing = new HashSet<>(modernJdbc.queryForList("SELECT payment_id FROM MODERN.payments", String.class));
        Set<Long> usedIds = new HashSet<>(modernJdbc.queryForList("SELECT id FROM MODERN.payments", Long.class));
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> rows = ordered(run.legacyRows(PAYMENTS), table.legacyKey());
        run.setCount(PAYMENTS, "read", rows.size());
        Map<String, Object[]> valid = new LinkedHashMap<>();
        for (Map<String, Object> legacyRow : rows) {
            RowContext ctx = context(PAYMENTS, legacyRow);
            Map<String, Object> row = mapPayment(ctx);
            if (skipped(run, table, ctx, seen, existing)) {
                continue;
            }
            String parentRejected = resolve(ctx, row, "loan_key", "loan_account_id", LOANS, loans, run, "LN_ACCT_NBR", "ORPHAN_LOAN");
            if (!reject(run, ctx, parentRejected)) {
                valid.put(ctx.key(), new Object[] {ctx, row});
            }
        }
        for (PaymentIdAssigner.Assignment assignment : paymentIds.assign(new ArrayList<>(valid.keySet()), usedIds)) {
            RowContext ctx = (RowContext) valid.get(assignment.paymentId())[0];
            @SuppressWarnings("unchecked")
            Map<String, Object> row = (Map<String, Object>) valid.get(assignment.paymentId())[1];
            insert("payments", row, assignment.id());
            ctx.flushTo(run, changeLog);
            run.insertedPaymentIds().put(assignment.paymentId(), assignment.id());
            if (assignment.derived()) {
                run.conversion(PAYMENTS + ".PMT_SEQ_NBR", "ID_DERIVED");
            } else {
                run.generatedPaymentIds().put(assignment.paymentId(), assignment.generatedReason());
                changeLog.record(run, PAYMENTS, assignment.paymentId(), "PMT_SEQ_NBR", assignment.paymentId(),
                        String.valueOf(assignment.id()), "ID_GENERATED", assignment.generatedReason());
            }
            run.count(PAYMENTS, "inserted");
        }
    }

    private boolean skipped(MigrationRun run, TableSpec table, RowContext ctx, Set<String> seen, Set<String> existing) {
        String key = ctx.key();
        if (key == null) {
            return false;
        }
        if (!seen.add(key)) {
            run.reject(new Rejection(table.legacy(), key, "DUPLICATE_SKIPPED", List.of("DUPLICATE_KEY"), false, null, null));
            changeLog.record(run, table.legacy(), key, table.legacyKey(), ctx.raw(table.legacyKey()), null,
                    "DUPLICATE_SKIPPED", "DUPLICATE_KEY: natural key already read in this run");
            return true;
        }
        if (existing.contains(key)) {
            run.count(table.legacy(), "already_migrated");
            changeLog.record(run, table.legacy(), key, null, null, null, "ALREADY_MIGRATED_SKIPPED", null);
            return true;
        }
        return false;
    }

    private boolean reject(MigrationRun run, RowContext ctx, String parentRejected) {
        String key = ctx.key() == null ? "<blank key>" : ctx.key();
        if (parentRejected != null) {
            run.reject(new Rejection(ctx.table(), key, "CHILD_OF_REJECTED", List.of(parentRejected), false, null, null));
            changeLog.record(run, ctx.table(), key, null, null, null, "CHILD_OF_REJECTED", parentRejected);
            return true;
        }
        if (ctx.hasErrors()) {
            run.reject(new Rejection(ctx.table(), key, "REJECTED", ctx.reasons(), false, null, null));
            ctx.rejectTo(run, changeLog, "REJECTED");
            return true;
        }
        return false;
    }

    private String resolve(RowContext ctx, Map<String, Object> row, String keyField, String idColumn, String parentTable,
                           Map<String, Long> parents, MigrationRun run, String legacyColumn, String orphanReason) {
        Object parentKey = row.remove(keyField);
        if (parentKey == null) {
            row.put(idColumn, null);
            return null;
        }
        if (run.rejectedKeys(parentTable).contains(parentKey.toString())) {
            return parentTable + ":" + parentKey + " was rejected";
        }
        Long id = parents.get(parentKey.toString());
        if (id == null) {
            ctx.error(legacyColumn, parentKey.toString(), orphanReason, "no " + parentTable + " row with key " + parentKey);
        }
        row.put(idColumn, id);
        return null;
    }

    private Map<String, Long> existingIds(TableSpec table) {
        Map<String, Long> ids = new HashMap<>();
        modernJdbc.query("SELECT " + table.modernKey() + ", id FROM MODERN." + table.modern(),
                rs -> { ids.put(rs.getString(1), rs.getLong(2)); });
        return ids;
    }

    private long insert(String table, Map<String, Object> row, Long explicitId) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (explicitId != null) {
            values.put("id", explicitId);
        }
        row.forEach((column, value) -> values.put(column, value instanceof Enum<?> e ? e.name() : value));
        String sql = "INSERT INTO MODERN." + table + " (" + String.join(", ", values.keySet()) + ") VALUES ("
                + String.join(", ", values.keySet().stream().map(c -> "?").toList()) + ")";
        Object[] args = values.values().toArray();
        if (explicitId != null) {
            modernJdbc.update(sql, args);
            return explicitId;
        }
        KeyHolder keys = new GeneratedKeyHolder();
        modernJdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[] {"ID"});
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /** After commit: no later insert may collide with a migrated ID (DV2, I9). */
    public void restartIdentities(MigrationRun run) {
        for (TableSpec table : TABLES) {
            Long next = modernJdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1 FROM MODERN." + table.modern(), Long.class);
            modernJdbc.execute("ALTER TABLE MODERN." + table.modern() + " ALTER COLUMN id RESTART WITH " + next);
            run.identityRestarts().put(table.modern(), next);
        }
        changeLog.audit(run, "SEQUENCE_RESTARTED " + run.identityRestarts());
    }
}
