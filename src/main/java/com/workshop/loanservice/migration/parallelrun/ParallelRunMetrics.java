package com.workshop.loanservice.migration.parallelrun;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory figures per route, operation and side (section 4.8). Reset with {@link #reset()}. */
public class ParallelRunMetrics {

    private static final Logger log = LoggerFactory.getLogger(ParallelRunMetrics.class);
    private static final int MAX_SAMPLES = 10_000;

    private final Map<String, Timing> timings = new ConcurrentHashMap<>();
    private final Map<String, Comparison> comparisons = new ConcurrentHashMap<>();

    static final class Timing {
        long calls;
        long errors;
        final List<Long> nanos = new ArrayList<>();

        synchronized void add(long elapsed, boolean error) {
            calls++;
            if (error) {
                errors++;
            }
            if (nanos.size() < MAX_SAMPLES) {
                nanos.add(elapsed);
            }
        }

        synchronized Map<String, Object> view() {
            List<Long> sorted = new ArrayList<>(nanos);
            sorted.sort(null);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("calls", calls);
            m.put("errors", errors);
            if (!sorted.isEmpty()) {
                m.put("minMs", ms(sorted.get(0)));
                m.put("avgMs", ms((long) sorted.stream().mapToLong(Long::longValue).average().orElse(0)));
                m.put("p95Ms", ms(sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1)));
                m.put("maxMs", ms(sorted.get(sorted.size() - 1)));
            }
            return m;
        }

        private static double ms(long nanos) {
            return Math.round(nanos / 1_000.0) / 1_000.0;
        }
    }

    static final class Comparison {
        long matches;
        long mismatches;
        long approvedDifferences;

        synchronized void add(boolean match, int approved) {
            if (match) {
                matches++;
            } else {
                mismatches++;
            }
            approvedDifferences += approved;
        }

        synchronized Map<String, Object> view() {
            return Map.of("matches", matches, "mismatches", mismatches, "approvedDifferences", approvedDifferences);
        }
    }

    public void time(MigrationRoute route, String operation, MigrationRoute.Side side, long nanos, boolean error) {
        timings.computeIfAbsent(route + "|" + operation + "|" + side, k -> new Timing()).add(nanos, error);
    }

    public void compared(MigrationRoute route, String operation, boolean match, int approved) {
        comparisons.computeIfAbsent(route + "|" + operation, k -> new Comparison()).add(match, approved);
    }

    public long mismatches() {
        return comparisons.values().stream().mapToLong(c -> c.mismatches).sum();
    }

    public long errors() {
        return timings.values().stream().mapToLong(t -> t.errors).sum();
    }

    /** route -> operation -> {legacy, modern, comparison} */
    public Map<String, Map<String, Map<String, Object>>> snapshot() {
        Map<String, Map<String, Map<String, Object>>> out = new TreeMap<>();
        timings.forEach((key, t) -> {
            String[] k = key.split("\\|");
            out.computeIfAbsent(k[0], r -> new TreeMap<>()).computeIfAbsent(k[1], o -> new TreeMap<>())
                    .put(k[2].toLowerCase(), t.view());
        });
        comparisons.forEach((key, c) -> {
            String[] k = key.split("\\|");
            out.computeIfAbsent(k[0], r -> new TreeMap<>()).computeIfAbsent(k[1], o -> new TreeMap<>())
                    .put("comparison", c.view());
        });
        return out;
    }

    public void reset() {
        log();
        timings.clear();
        comparisons.clear();
    }

    public void log() {
        log.info("Parallel-run metrics: {}", snapshot());
    }
}
