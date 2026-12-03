package com.workshop.loanservice.migration.utility;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.migration.parallelrun.ParallelRunComparator;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanOperations;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C15 contract test: every nullable legacy column (all but the primary keys, read from {@code schema-legacy.sql}) is
 * set in turn to NULL, '' and whitespace on every row (and API text also to padded text, within the column length), migrated with the real
 * utility, then every endpoint is called on the legacy and the modern service and the outputs compared. Only ID1
 * and ID2 may differ. A column the modern schema requires must instead give exactly its MISSING_REQUIRED rejections,
 * and a KL9/D4 stop column must stop the run on that check.
 * <p>C16: padded natural keys, with their references, are kept as stored, so the API answers the padded and the
 * trimmed ID exactly as legacy does; a reference that only matches after trimming is an orphan and stops the run.
 */
class NullableFieldContractIT extends MigrationTestSupport {

    /** Columns mapped to NOT NULL modern columns (rule C1). */
    static final Set<String> REQUIRED = Set.of(
            "CDW_BORR_MSTR.BORR_FST_NM", "CDW_BORR_MSTR.BORR_LST_NM", "CDW_BORR_MSTR.BORR_STAT_CD",
            "CDW_LN_PROD.PROD_DESC_TXT", "CDW_LN_PROD.PROD_TYP_CD", "CDW_LN_PROD.PROD_TERM_MOS",
            "CDW_LN_PROD.PROD_RT_TYP", "CDW_LN_PROD.PROD_STAT_CD",
            "CDW_LN_ACCT.BORR_ID", "CDW_LN_ACCT.PROD_CD", "CDW_LN_ACCT.LN_ORIG_AMT", "CDW_LN_ACCT.LN_CURR_BAL",
            "CDW_LN_ACCT.LN_INT_RT", "CDW_LN_ACCT.LN_TERM_MOS", "CDW_LN_ACCT.LN_PMT_AMT", "CDW_LN_ACCT.LN_ORIG_DT",
            "CDW_LN_ACCT.LN_MAT_DT", "CDW_LN_ACCT.LN_STAT_CD",
            "CDW_PMT_HIST.LN_ACCT_NBR", "CDW_PMT_HIST.PMT_DT", "CDW_PMT_HIST.PMT_AMT", "CDW_PMT_HIST.PMT_TYP_CD",
            "CDW_PMT_HIST.PMT_STAT_CD");

    /** Stop checks on dropped columns (KL9). A padded master name also stops on D4: the copies no longer match. */
    static final Map<String, String> STOPS = Map.of(
            "CDW_BORR_MSTR.BORR_REC_TYP", "KL9-REC-TYPE",
            "CDW_LN_ACCT.BORR_FST_NM", "D4-COPIED-NAMES",
            "CDW_LN_ACCT.BORR_LST_NM", "D4-COPIED-NAMES");

    /** Text the API returns, stored verbatim (C15); these also get a padded variant. */
    static final Set<String> API_TEXT = Set.of(
            "CDW_BORR_MSTR.BORR_FST_NM", "CDW_BORR_MSTR.BORR_LST_NM", "CDW_BORR_MSTR.BORR_MID_INIT",
            "CDW_BORR_MSTR.BORR_CTY_NM", "CDW_BORR_MSTR.BORR_ST_CD", "CDW_BORR_MSTR.BORR_PH_NBR",
            "CDW_BORR_MSTR.BORR_EMAIL_ADDR", "CDW_BORR_MSTR.BORR_EMP_STAT", "CDW_LN_PROD.PROD_DESC_TXT",
            "CDW_LN_ACCT.PROP_ADDR_LN1", "CDW_LN_ACCT.PROP_CTY_NM", "CDW_LN_ACCT.PROP_ST_CD", "CDW_LN_ACCT.PROP_ZIP_CD");

    @Autowired
    LoanOperations legacyApi;
    @Autowired
    BorrowerRepository borrowers;
    @Autowired
    LoanAccountRepository loans;
    @Autowired
    PaymentRepository payments;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    ObjectMapper objectMapper;

    static Stream<Arguments> nullableColumns() throws IOException {
        String ddl = Files.readString(Path.of("src/main/resources/schema-legacy.sql"));
        List<Arguments> cases = new ArrayList<>();
        Matcher table = Pattern.compile("CREATE TABLE (\\w+) \\((.*?)\\);", Pattern.DOTALL).matcher(ddl);
        while (table.find()) {
            for (String line : table.group(2).split("\n")) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("--") || trimmed.contains("PRIMARY KEY")) {
                    continue;
                }
                String column = table.group(1) + "." + trimmed.split("\\s+")[0];
                Matcher length = Pattern.compile("VARCHAR\\((\\d+)\\)").matcher(trimmed);
                int max = length.find() ? Integer.parseInt(length.group(1)) : 1;
                cases.add(Arguments.of(column, "NULL"));
                cases.add(Arguments.of(column, "''"));
                cases.add(Arguments.of(column, "'" + " ".repeat(Math.min(3, max)) + "'"));
                if (API_TEXT.contains(column) && max > 2) {
                    cases.add(Arguments.of(column, "LEFT(CONCAT(' ', %s, ' '), " + max + ")"));
                }
            }
        }
        assertThat(cases).hasSizeGreaterThan(200);
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("nullableColumns")
    void legacyAndModernReturnTheSameApiOutput(String column, String value) {
        String[] parts = column.split("\\.");
        legacy.update("UPDATE LEGACY." + parts[0] + " SET " + parts[1] + " = " + value.formatted(parts[1]));
        int exit = runner.migrate();
        MigrationRun run = runner.lastRun();

        if (REQUIRED.contains(column) && !value.startsWith("LEFT")) {
            assertThat(exit).isNotZero();
            List<Rejection> rejected = run.rejections().stream().filter(r -> r.change().equals("REJECTED")).toList();
            assertThat(rejected).isNotEmpty().allSatisfy(r -> {
                assertThat(r.table()).isEqualTo(parts[0]);
                assertThat(r.reasons()).containsExactly(parts[1] + ":MISSING_REQUIRED");
            });
            assertThat(count("borrowers") + count("loan_accounts") + count("loan_products") + count("payments")).isZero();
            return;
        }
        String stop = STOPS.get(column);
        if (stop == null && value.startsWith("LEFT") && column.matches("CDW_BORR_MSTR\\.BORR_(FST|LST)_NM")) {
            stop = "D4-COPIED-NAMES";
        }
        if (stop != null) {
            assertThat(exit).isNotZero();
            assertThat(checks()).containsEntry(stop, false);
            return;
        }
        assertThat(exit).as("exit code, errors " + run.errors() + ", rejections " + run.rejections() + ", checks " + checks()).isZero();
        assertThat(run.rejections()).isEmpty();
        assertThat(run.checks()).allMatch(CheckResult::passed);
        assertThat(apiDiscrepancies()).isEmpty();
    }

    static Stream<Arguments> paddedKeys() {
        String borrowers = "UPDATE LEGACY.CDW_BORR_MSTR SET BORR_ID = CONCAT(' ', BORR_ID, ' ')";
        String loanBorrowers = "UPDATE LEGACY.CDW_LN_ACCT SET BORR_ID = CONCAT(' ', BORR_ID, ' ')";
        String products = "UPDATE LEGACY.CDW_LN_PROD SET PROD_CD = CONCAT(' ', PROD_CD, ' ')";
        String loanProducts = "UPDATE LEGACY.CDW_LN_ACCT SET PROD_CD = CONCAT(' ', PROD_CD, ' ')";
        String loans = "UPDATE LEGACY.CDW_LN_ACCT SET LN_ACCT_NBR = CONCAT(' ', LN_ACCT_NBR, ' ')";
        String paymentLoans = "UPDATE LEGACY.CDW_PMT_HIST SET LN_ACCT_NBR = CONCAT(' ', LN_ACCT_NBR, ' ')";
        String payments = "UPDATE LEGACY.CDW_PMT_HIST SET PMT_SEQ_NBR = CONCAT(' ', PMT_SEQ_NBR, ' ')";
        return Stream.of(
                Arguments.of("borrower keys and references", List.of(borrowers, loanBorrowers), null),
                Arguments.of("product keys and references", List.of(products, loanProducts), null),
                Arguments.of("loan keys and references", List.of(loans, paymentLoans), null),
                Arguments.of("payment keys", List.of(payments), null),
                Arguments.of("borrower references only", List.of(loanBorrowers), "CDW_LN_ACCT.BORR_ID:ORPHAN_BORROWER"),
                Arguments.of("product references only", List.of(loanProducts), "CDW_LN_ACCT.PROD_CD:ORPHAN_PRODUCT"),
                Arguments.of("loan references only", List.of(paymentLoans), "CDW_PMT_HIST.LN_ACCT_NBR:ORPHAN_LOAN"));
    }

    @ParameterizedTest(name = "padded {0}")
    @MethodSource("paddedKeys")
    void paddedKeysKeepTheApiOutput(String name, List<String> updates, String orphan) {
        updates.forEach(legacy::update);
        int exit = runner.migrate();
        MigrationRun run = runner.lastRun();
        if (orphan != null) {
            String[] parts = orphan.split("[.:]");
            assertThat(exit).isNotZero();
            List<Rejection> rejected = run.rejections().stream().filter(r -> r.change().equals("REJECTED")).toList();
            assertThat(rejected).isNotEmpty().allSatisfy(r -> {
                assertThat(r.table()).isEqualTo(parts[0]);
                assertThat(r.reasons()).containsExactly(parts[1] + ":" + parts[2]);
            });
            assertThat(count("borrowers") + count("loan_accounts") + count("loan_products") + count("payments")).isZero();
            return;
        }
        assertThat(exit).as("exit code, errors " + run.errors() + ", rejections " + run.rejections() + ", checks " + checks()).isZero();
        assertThat(run.rejections()).isEmpty();
        assertThat(run.checks()).allMatch(CheckResult::passed);
        assertThat(run.changes()).filteredOn(c -> c.change().equals("KEPT_AS_STORED")).isNotEmpty();
        assertThat(apiDiscrepancies()).isEmpty();
    }

    private List<String> apiDiscrepancies() {
        LoanOperations modernApi = new LoanService(borrowers, loans, payments);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        ParallelRunComparator comparator = new ParallelRunComparator(objectMapper);
        List<String> failures = new ArrayList<>();
        compare(comparator, tx, failures, "loans-list", legacyApi::getAllLoans, modernApi::getAllLoans);
        compare(comparator, tx, failures, "borrowers-list", legacyApi::getAllBorrowers, modernApi::getAllBorrowers);
        for (String id : withTrimmed(legacy.queryForList("SELECT LN_ACCT_NBR FROM LEGACY.CDW_LN_ACCT", String.class))) {
            compare(comparator, tx, failures, "loan-" + id, () -> legacyApi.getLoanById(id), () -> modernApi.getLoanById(id));
            compare(comparator, tx, failures, "payments-" + id, () -> legacyApi.getPaymentsByLoan(id), () -> modernApi.getPaymentsByLoan(id));
        }
        for (String id : withTrimmed(legacy.queryForList("SELECT BORR_ID FROM LEGACY.CDW_BORR_MSTR", String.class))) {
            compare(comparator, tx, failures, "borrower-" + id, () -> legacyApi.getBorrowerById(id), () -> modernApi.getBorrowerById(id));
        }
        return failures;
    }

    /** Each stored ID, plus its trimmed form when it is padded: legacy answers that one as unknown. */
    private static List<String> withTrimmed(List<String> ids) {
        return ids.stream().flatMap(id -> Stream.of(id, id.strip())).distinct().toList();
    }

    private static void compare(ParallelRunComparator comparator, TransactionTemplate tx, List<String> failures,
                                String caseName, Supplier<Object> legacyCall, Supplier<Object> modernCall) {
        Object legacyResult = call(legacyCall);
        Object modernResult = tx.execute(status -> call(modernCall));
        if (legacyResult instanceof Failed || modernResult instanceof Failed) {
            if (!(legacyResult instanceof Failed && modernResult instanceof Failed)) {
                failures.add(caseName + ": legacy " + legacyResult + ", modern " + modernResult);
            }
            return;
        }
        comparator.compare(caseName, legacyResult, modernResult).discrepancies()
                .forEach(d -> failures.add(caseName + " " + d));
    }

    /** Both services fail as HTTP 500 the same way; only the fact of failing is part of the contract. */
    private record Failed(String exception) {
    }

    private static Object call(Supplier<Object> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            return new Failed(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
