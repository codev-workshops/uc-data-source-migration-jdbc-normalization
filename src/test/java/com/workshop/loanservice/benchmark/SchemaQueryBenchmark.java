package com.workshop.loanservice.benchmark;

import com.workshop.loanservice.migration.ReconciliationScript;
import com.workshop.loanservice.migration.ReconciliationScript.Block;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Times each {@link QueryPair} on the legacy VARCHAR schema, the legacy schema with the modern
 * index set added, and the typed modern schema. Skipped unless {@code -Dbenchmark=true}:
 * <pre>./mvnw test -Dtest=SchemaQueryBenchmark -Dbenchmark=true</pre>
 * Optional: {@code -Dbenchmark.sizes=1000,10000,100000}, {@code -Dbenchmark.warmup=10},
 * {@code -Dbenchmark.runs=30}. Writes {@code target/benchmark-results.md}.
 */
@Tag("benchmark")
@EnabledIfSystemProperty(named = "benchmark", matches = "true")
class SchemaQueryBenchmark {

    private static final Pattern PLAN_STEP = Pattern.compile("/\\* PUBLIC\\.([A-Z0-9_]+)(\\.tableScan)?");

    private record Timing(double medianMs, double p95Ms, String plan) {
    }

    @Test
    void benchmark() throws IOException {
        int[] sizes = Arrays.stream(System.getProperty("benchmark.sizes", "1000,10000,100000").split(","))
                .map(String::trim).mapToInt(Integer::parseInt).toArray();
        int warmup = Integer.getInteger("benchmark.warmup", 10);
        int runs = Integer.getInteger("benchmark.runs", 30);

        StringBuilder report = new StringBuilder()
                .append("# Legacy vs modern schema query benchmark\n\n")
                .append(String.format("H2 %s in memory, Java %s, %d warm-up + %d timed runs per query. "
                                + "Times are median ms (p95 in brackets).%n%n",
                        org.h2.engine.Constants.FULL_VERSION, System.getProperty("java.version"), warmup, runs));

        for (int size : sizes) {
            try (BenchmarkDatabase db = BenchmarkDatabase.create(size)) {
                verifySameData(db);
                List<QueryPair> pairs = QueryPair.all(db);
                Map<String, Timing> legacy = new LinkedHashMap<>();
                Map<String, Timing> modern = new LinkedHashMap<>();
                Map<String, Timing> indexed = new LinkedHashMap<>();
                for (QueryPair pair : pairs) {
                    legacy.put(pair.name(), time(db, pair, true, warmup, runs));
                    modern.put(pair.name(), time(db, pair, false, warmup, runs));
                }
                db.addLegacyIndexes();
                for (QueryPair pair : pairs) {
                    indexed.put(pair.name(), time(db, pair, true, warmup, runs));
                }
                report.append(String.format("## %,d payments / %,d loans / %,d borrowers%n%n",
                                db.payments(), db.loans(), db.borrowers()))
                        .append("| Query | Legacy | Legacy + indexes | Modern | Legacy ÷ modern | Legacy + indexes ÷ modern "
                                + "| Legacy plan | Legacy + indexes plan | Modern plan |\n")
                        .append("|---|---|---|---|---|---|---|---|---|\n");
                for (QueryPair pair : pairs) {
                    Timing l = legacy.get(pair.name());
                    Timing i = indexed.get(pair.name());
                    Timing m = modern.get(pair.name());
                    report.append(String.format(Locale.ROOT, "| %s | %s | %s | %s | %.1fx | %.1fx | %s | %s | %s |%n",
                            pair.description(), cell(l), cell(i), cell(m),
                            l.medianMs() / m.medianMs(), i.medianMs() / m.medianMs(), l.plan(), i.plan(), m.plan()));
                }
                report.append('\n');
            }
        }

        Path out = Path.of("target", "benchmark-results.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report);
        System.out.println(report);
    }

    private static void verifySameData(BenchmarkDatabase db) {
        for (Block block : ReconciliationScript.load().values()) {
            if (block.isCheck()) {
                assertThat(db.query(block.sql())).as(block.id()).isEmpty();
            }
        }
        for (QueryPair pair : QueryPair.all(db)) {
            assertThat(db.query(pair.legacy())).as(pair.name()).isEqualTo(db.query(pair.modern()));
        }
    }

    private static Timing time(BenchmarkDatabase db, QueryPair pair, boolean legacy, int warmup, int runs) {
        for (int run = 0; run < warmup; run++) {
            db.drain(legacy ? pair.legacy(run) : pair.modern(run));
        }
        double[] ms = new double[runs];
        for (int run = 0; run < runs; run++) {
            String sql = legacy ? pair.legacy(warmup + run) : pair.modern(warmup + run);
            long start = System.nanoTime();
            db.drain(sql);
            ms[run] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(ms);
        String plan = plan(db.explain(legacy ? pair.legacy(0) : pair.modern(0)));
        return new Timing(ms[runs / 2], ms[(int) Math.ceil(runs * 0.95) - 1], plan);
    }

    /** Summarises an H2 EXPLAIN into the access path per table, e.g. "CDW_PMT_HIST scan". */
    private static String plan(String explain) {
        Set<String> steps = new LinkedHashSet<>();
        Matcher m = PLAN_STEP.matcher(explain);
        while (m.find()) {
            steps.add(m.group(2) != null ? m.group(1) + " scan" : m.group(1).toLowerCase(Locale.ROOT));
        }
        return String.join(", ", new ArrayList<>(steps));
    }

    private static String cell(Timing t) {
        return String.format(Locale.ROOT, "%.3f (%.3f)", t.medianMs(), t.p95Ms());
    }
}
