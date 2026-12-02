package com.workshop.loanservice.migration.perf;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.workshop.loanservice.legacy.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.legacy.repository.LegacyPaymentRepository;
import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.migration.parallelrun.ParallelRunComparator;
import com.workshop.loanservice.migration.utility.CheckResult;
import com.workshop.loanservice.migration.utility.MigrationRun;
import com.workshop.loanservice.migration.utility.MigrationRunner;
import com.workshop.loanservice.migration.perf.PerfDataGenerator.Dataset;
import com.workshop.loanservice.migration.perf.PerfDataGenerator.Tier;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanOperations;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S4B benchmark (proposal section 7.8). Runs only with {@code ./mvnw verify -Pperformance}, after the whole
 * accuracy suite passed. P1 generate legacy rows, P2 migrate them with the real utility, P3 verify, P4 measure.
 */
@Tag("performance")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "app.loan-service.mode=modern",
        "spring.jpa.show-sql=false",
        "logging.level.root=WARN",
        "logging.level.com.workshop.loanservice.migration.perf=INFO",
        "app.loan-service.fail-on-empty-modern=false",
        "app.migration.enabled=true",
        "app.migration.report-dir=target/perf/migration/reports",
        "app.migration.audit-log=target/perf/migration/migration-audit.log",
        "app.backup.dir=target/perf/migration/backups"})
class SchemaPerformanceBenchmarkTest {

    private static final int WARMUP = 5;
    private static final int MEASURED = 30;
    private static final int SAMPLE = 50;

    @DynamicPropertySource
    static void perfDatabase(DynamicPropertyRegistry registry) {
        String file = "./target/perf/db/loandb_perf-" + java.util.UUID.randomUUID();
        registry.add("spring.datasource.url", () -> fileUrl(file, "MODERN"));
        registry.add("app.datasource.legacy.url", () -> fileUrl(file, "LEGACY"));
    }

    /** A file database, like the application's, so Q4 can measure the stored size. */
    private static String fileUrl(String file, String schema) {
        return "jdbc:h2:file:" + file + ";INIT=CREATE SCHEMA IF NOT EXISTS " + schema + "\\;SET SCHEMA " + schema;
    }

    @Value("${app.perf.scale:small}")
    String scale;
    @Autowired
    MigrationRunner runner;
    @Autowired
    LoanOperations modern;
    @Autowired
    com.workshop.loanservice.legacy.service.LoanService legacyService;
    @Autowired
    LegacyLoanAccountRepository legacyLoans;
    @Autowired
    LegacyPaymentRepository legacyPayments;
    @Autowired
    LoanAccountRepository modernLoans;
    @Autowired
    PaymentRepository modernPayments;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    @Qualifier("legacyDataSource")
    DataSource legacyDataSource;

    private final Map<String, Map<String, long[]>> timings = new LinkedHashMap<>();
    private final Map<String, String> groups = new LinkedHashMap<>();
    private long sink;

    @Test
    void benchmark() throws IOException {
        Tier tier = Tier.of(scale);
        JdbcTemplate jdbc = new JdbcTemplate(legacyDataSource);
        PerfDataGenerator generator = new PerfDataGenerator();

        long t0 = System.nanoTime();
        Dataset data = generator.generate(tier, PerfDataGenerator.SEED);
        generator.write(jdbc, data);
        long generateMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        assertThat(runner.migrate()).as("P2 migration exit code").isZero();
        long migrateMs = (System.nanoTime() - t0) / 1_000_000;
        MigrationRun run = runner.lastRun();

        // P3: verify before measuring; a failure stops the run before any timing.
        assertThat(run.rejections()).as("R4: zero rejections").isEmpty();
        assertThat(run.dataQuality()).as("no data-quality findings").isEmpty();
        assertThat(run.checks()).allMatch(CheckResult::passed);
        assertThat(run.checks()).extracting(CheckResult::id)
                .contains("I1", "I2", "I3", "I4", "I5", "I6", "I7", "I8", "I9", "I10", "I11", "DQ1");
        LoanOperations legacy = new LegacyLoanServiceAdapter(legacyService);
        Random random = new Random(PerfDataGenerator.SEED);
        List<String> loanIds = sample(random, data.loans());
        List<String> borrowerIds = sample(random, data.borrowers());
        Map<String, Integer> approved = verifySample(legacy, loanIds, borrowerIds, tier);

        List<LocalDate> rangeStarts = new ArrayList<>();
        for (int i = 0; i < SAMPLE; i++) {
            rangeStarts.add(LocalDate.of(2023, 1, 1).plusDays(random.nextInt(700)));
        }
        Map<String, Object[]> typedQueries = typedQueries(jdbc, rangeStarts);
        typedQueries.forEach((name, q) -> assertThat(resultOf(q, 0, true)).as("Q3 same answer: " + name)
                .isEqualTo(resultOf(q, 0, false)));

        Map<String, Long> sizes = sizes(jdbc);
        measureAll("V1", legacy, loanIds, borrowerIds, typedQueries, tier);
        new ResourceDatabasePopulator(new ClassPathResource("migration/perf/legacy-indexes.sql")).execute(legacyDataSource);
        measureAll("V2", legacy, loanIds, borrowerIds, typedQueries, tier);

        writeReport(tier, generateMs, migrateMs, run, approved, sizes);
    }

    private Map<String, Integer> verifySample(LoanOperations legacy, List<String> loanIds, List<String> borrowerIds, Tier tier) {
        ParallelRunComparator comparator = new ParallelRunComparator(objectMapper);
        Map<String, Integer> approved = new LinkedHashMap<>(Map.of("ID1", 0, "ID2", 0));
        List<ParallelRunComparator.Result> results = new ArrayList<>();
        for (String id : loanIds) {
            results.add(comparator.compare("loan-" + id, legacy.getLoanById(id), modern.getLoanById(id)));
            results.add(comparator.compare("payments-" + id, legacy.getPaymentsByLoan(id), modern.getPaymentsByLoan(id)));
        }
        for (String id : borrowerIds) {
            results.add(comparator.compare("borrower-" + id, legacy.getBorrowerById(id), modern.getBorrowerById(id)));
        }
        if (tier == Tier.SMALL) {
            results.add(comparator.compare("loans-list", legacy.getAllLoans(), modern.getAllLoans()));
            results.add(comparator.compare("borrowers-list", legacy.getAllBorrowers(), modern.getAllBorrowers()));
        }
        for (ParallelRunComparator.Result r : results) {
            assertThat(r.discrepancies()).as("P3: DTO sample has zero discrepancies").isEmpty();
            r.approvedBy().forEach(rule -> approved.merge(rule, 1, Integer::sum));
        }
        return approved;
    }

    private void measureAll(String variant, LoanOperations legacy, List<String> loanIds, List<String> borrowerIds,
                            Map<String, Object[]> typedQueries, Tier tier) {
        group("Q1 API");
        measure("getLoanById", variant, i -> legacy.getLoanById(loanIds.get(i)), i -> modern.getLoanById(loanIds.get(i)));
        measure("getPaymentsByLoan", variant, i -> legacy.getPaymentsByLoan(loanIds.get(i)), i -> modern.getPaymentsByLoan(loanIds.get(i)));
        measure("getBorrowerById", variant, i -> legacy.getBorrowerById(borrowerIds.get(i)), i -> modern.getBorrowerById(borrowerIds.get(i)));
        if (tier == Tier.SMALL) {
            measure("getAllLoans", variant, i -> legacy.getAllLoans(), i -> modern.getAllLoans());
            measure("getAllBorrowers", variant, i -> legacy.getAllBorrowers(), i -> modern.getAllBorrowers());
        }
        group("Q2 key lookup");
        measure("loan by number", variant, i -> legacyLoans.findById(loanIds.get(i)), i -> modernLoans.findByAccountNumber(loanIds.get(i)));
        measure("payments by loan", variant, i -> legacyPayments.findByLoanAccountNumber(loanIds.get(i)),
                i -> modernPayments.findByLoanAccountAccountNumberOrderByPaymentDateDescPaymentIdDesc(loanIds.get(i)));
        measure("loans by borrower", variant, i -> legacyLoans.findByBorrowerId(borrowerIds.get(i)),
                i -> modernLoans.findByBorrowerExternalIdOrderByIdAsc(borrowerIds.get(i)));
        group("Q3 typed query");
        typedQueries.forEach((name, q) -> measure(name, variant, i -> resultOf(q, i, true), i -> resultOf(q, i, false)));
    }

    /** Each query: {legacy SQL, modern SQL, JdbcTemplate, parameters per sample index or null}. */
    private Map<String, Object[]> typedQueries(JdbcTemplate jdbc, List<LocalDate> rangeStarts) {
        IntFunction<Object[]> range = i -> new Object[] {Date.valueOf(rangeStarts.get(i)), Date.valueOf(rangeStarts.get(i).plusDays(30))};
        Map<String, Object[]> q = new LinkedHashMap<>();
        q.put("payments in a 30-day range", new Object[] {
                "SELECT COUNT(*), SUM(CAST(REPLACE(PMT_AMT, ',', '') AS DECIMAL(12,2))) FROM LEGACY.CDW_PMT_HIST"
                        + " WHERE PARSEDATETIME(PMT_DT, 'MM/dd/yyyy') BETWEEN ? AND ?",
                "SELECT COUNT(*), SUM(total_amount) FROM MODERN.payments WHERE payment_date BETWEEN ? AND ?", jdbc, range});
        q.put("balance by loan status", new Object[] {
                "SELECT CASE LN_STAT_CD WHEN 'ACT' THEN 'ACTIVE' WHEN 'CLO' THEN 'CLOSED' WHEN 'DFT' THEN 'DEFAULT' ELSE 'FORBEARANCE' END s,"
                        + " COUNT(*), SUM(CAST(REPLACE(LN_CURR_BAL, ',', '') AS DECIMAL(12,2))) FROM LEGACY.CDW_LN_ACCT GROUP BY s ORDER BY s",
                "SELECT status, COUNT(*), SUM(current_balance) FROM MODERN.loan_accounts GROUP BY status ORDER BY status", jdbc, null});
        q.put("loans over 30 days delinquent", new Object[] {
                "SELECT COUNT(*) FROM LEGACY.CDW_LN_ACCT WHERE CAST(NULLIF(TRIM(LN_DLQ_DAYS), '') AS INT) > 30",
                "SELECT COUNT(*) FROM MODERN.loan_accounts WHERE delinquency_days > 30", jdbc, null});
        q.put("active borrowers", new Object[] {
                "SELECT COUNT(*) FROM LEGACY.CDW_BORR_MSTR WHERE BORR_STAT_CD = 'ACT'",
                "SELECT COUNT(*) FROM MODERN.borrowers WHERE status = 'ACTIVE'", jdbc, null});
        return q;
    }

    @SuppressWarnings("unchecked")
    private static List<List<String>> resultOf(Object[] q, int i, boolean legacy) {
        Object[] args = q[3] == null ? new Object[0] : ((IntFunction<Object[]>) q[3]).apply(i);
        return ((JdbcTemplate) q[2]).query((String) q[legacy ? 0 : 1], (rs, n) -> {
            List<String> row = new ArrayList<>();
            for (int c = 1; c <= rs.getMetaData().getColumnCount(); c++) {
                Object v = rs.getObject(c);
                row.add(v instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : String.valueOf(v));
            }
            return row;
        }, args);
    }

    private void group(String name) {
        groups.put("__current", name);
    }

    private void measure(String op, String legacyVariant, IntFunction<Object> legacy, IntFunction<Object> modern) {
        String key = groups.get("__current") + " | " + op;
        groups.putIfAbsent(key, groups.get("__current"));
        long[] l = new long[MEASURED];
        long[] m = new long[MEASURED];
        for (int i = 0; i < WARMUP + MEASURED; i++) {
            int id = i % SAMPLE;
            boolean legacyFirst = i % 2 == 0;
            long a = time(legacyFirst ? legacy : modern, id);
            long b = time(legacyFirst ? modern : legacy, id);
            if (i >= WARMUP) {
                l[i - WARMUP] = legacyFirst ? a : b;
                m[i - WARMUP] = legacyFirst ? b : a;
            }
        }
        Map<String, long[]> byVariant = timings.computeIfAbsent(key, k -> new LinkedHashMap<>());
        byVariant.put(legacyVariant, l);
        byVariant.putIfAbsent("V3", m);
    }

    private long time(IntFunction<Object> call, int id) {
        long start = System.nanoTime();
        Object result = call.apply(id);
        long elapsed = System.nanoTime() - start;
        sink += result == null ? 0 : result.hashCode();
        return elapsed;
    }

    private static String stats(long[] nanos) {
        long[] s = nanos.clone();
        java.util.Arrays.sort(s);
        return String.format("%.2f / %.2f / %.2f", s[s.length / 2] / 1e6, s[(int) Math.ceil(s.length * 0.95) - 1] / 1e6, s[s.length - 1] / 1e6);
    }

    private static double median(long[] nanos) {
        long[] s = nanos.clone();
        java.util.Arrays.sort(s);
        return s[s.length / 2] / 1e6;
    }

    private static Map<String, Long> sizes(JdbcTemplate jdbc) {
        Map<String, Long> sizes = new LinkedHashMap<>();
        for (String t : List.of("LEGACY.CDW_BORR_MSTR", "LEGACY.CDW_LN_PROD", "LEGACY.CDW_LN_ACCT", "LEGACY.CDW_PMT_HIST",
                "MODERN.borrowers", "MODERN.loan_products", "MODERN.loan_accounts", "MODERN.payments")) {
            sizes.put(t, jdbc.queryForObject("SELECT DISK_SPACE_USED(?)", Long.class, t));
        }
        return sizes;
    }

    private static List<String> sample(Random random, List<Object[]> rows) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < SAMPLE; i++) {
            ids.add((String) rows.get(random.nextInt(rows.size()))[0]);
        }
        return ids;
    }

    private void writeReport(Tier tier, long generateMs, long migrateMs, MigrationRun run, Map<String, Integer> approved,
                             Map<String, Long> sizes) throws IOException {
        Path dir = Path.of("target", "perf", tier.name());
        Files.createDirectories(dir);
        StringBuilder md = new StringBuilder("# Performance benchmark, tier `" + tier.name() + "`\n\n");
        md.append(String.format("Data: %,d borrowers, %,d products, %,d loans, %,d payments; seed %d.%n%n",
                tier.borrowers(), tier.products(), tier.loans(), tier.payments(), PerfDataGenerator.SEED));
        md.append("## P3 verification (before any timing)\n\n");
        md.append("- Migration: exit 0, ").append(run.rejections().size()).append(" rejections, ")
                .append(run.dataQuality().size()).append(" data-quality findings; checks ")
                .append(run.checks().stream().map(c -> c.id() + (c.passed() ? "" : " FAILED")).collect(Collectors.joining(", ")))
                .append(" passed.\n");
        md.append("- DTO sample (" + SAMPLE + " loans with payments, " + SAMPLE + " borrowers" + (tier == Tier.SMALL ? ", both lists" : "")
                + "): 0 discrepancies; approved differences " + approved + ".\n");
        md.append("- Q3: legacy and modern queries return the same answer.\n\n");
        md.append("## Timings\n\nUnit: milliseconds (ms) per call, shown as median / p95 / max of " + MEASURED + " measured runs after " + WARMUP + " warm-ups. 0.00 means under 0.005 ms.\n\n");
        md.append("V1 legacy as is; V2 legacy plus equivalent indexes (`migration/perf/legacy-indexes.sql`); V3 modern. Speed-up is the legacy median divided by the modern median: above 1x the modern side is faster.\n\n");
        md.append("| Group | Operation | V1 legacy (ms) | V2 legacy + indexes (ms) | V3 modern (ms) | Modern speed-up vs V1 (x) | vs V2 (x) |\n|---|---|---|---|---|---|---|\n");
        StringBuilder json = new StringBuilder("{\"tier\":\"" + tier.name() + "\",\"timingsMs\":{");
        timings.forEach((key, v) -> {
            String[] parts = key.split(" \\| ", 2);
            md.append(String.format("| %s | %s | %s | %s | %s | %.1fx | %.1fx |%n", parts[0], parts[1], stats(v.get("V1")),
                    stats(v.get("V2")), stats(v.get("V3")), median(v.get("V1")) / median(v.get("V3")),
                    median(v.get("V2")) / median(v.get("V3"))));
            json.append(String.format("\"%s\":{\"V1\":%.3f,\"V2\":%.3f,\"V3\":%.3f},", key, median(v.get("V1")),
                    median(v.get("V2")), median(v.get("V3"))));
        });
        json.setLength(json.length() - 1);
        json.append("},\"migrationMs\":").append(migrateMs).append("}\n");
        md.append("\n## Q4 storage and load\n\n| Table | Size (bytes, H2 `DISK_SPACE_USED`) |\n|---|---|\n");
        sizes.forEach((t, b) -> md.append(String.format("| `%s` | %,d |%n", t, b)));
        long rows = (long) tier.borrowers() + tier.products() + tier.loans() + tier.payments();
        md.append(String.format("%nGenerate and insert legacy rows: %,d ms. `--migrate` (backup, migrate, checks, reports): %,d ms, %,.0f rows/s.%n",
                generateMs, migrateMs, rows * 1000.0 / Math.max(1, migrateMs)));
        md.append("\n## Environment\n\n").append(environment()).append("\nAbsolute numbers depend on this machine; compare variants, not machines.\n");
        Files.writeString(dir.resolve("benchmark.md"), md.toString());
        Files.writeString(dir.resolve("benchmark.json"), json.toString());
        System.out.println(md + "\n(sink " + sink + ")");
    }

    private String environment() {
        Runtime rt = Runtime.getRuntime();
        String cpu = "unknown";
        try {
            cpu = Files.readAllLines(Path.of("/proc/cpuinfo")).stream().filter(l -> l.startsWith("model name"))
                    .findFirst().map(l -> l.substring(l.indexOf(':') + 1).strip()).orElse(cpu);
        } catch (IOException | RuntimeException ignored) {
            // not Linux
        }
        String h2 = new JdbcTemplate(legacyDataSource).queryForObject("SELECT H2VERSION()", String.class);
        return String.format("- Java %s (%s)%n- OS %s %s%n- CPU %s, %d processors%n- Max heap %,d MB%n- H2 %s, file database under `target/perf/db`%n- JVM args %s%n",
                System.getProperty("java.version"), System.getProperty("java.vm.name"), System.getProperty("os.name"),
                System.getProperty("os.version"), cpu, rt.availableProcessors(), rt.maxMemory() / 1_048_576, h2,
                ManagementFactory.getRuntimeMXBean().getInputArguments());
    }
}
