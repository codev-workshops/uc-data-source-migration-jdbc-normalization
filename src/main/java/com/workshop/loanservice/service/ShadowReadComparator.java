package com.workshop.loanservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * SHADOW mode: returns the primary read's result (or rethrows its exception) after also running
 * the shadow read and comparing the two. A difference is logged and counted; it never changes
 * the response.
 *
 * Results are compared as JSON trees with numbers compared by value, so legacy {@code 285000}
 * equals modern {@code 285000.00}. Two exceptions count as a match (both would be HTTP 500).
 */
@Component
public class ShadowReadComparator {

    private static final Logger log = LoggerFactory.getLogger(ShadowReadComparator.class);
    private static final int MAX_RECENT_MISMATCHES = 20;

    private static final Comparator<JsonNode> NUMERIC_AWARE = (a, b) -> {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    };

    private final ObjectMapper objectMapper;
    private final AtomicLong comparisons = new AtomicLong();
    private final AtomicLong mismatches = new AtomicLong();
    private final Deque<Mismatch> recentMismatches = new ConcurrentLinkedDeque<>();

    public ShadowReadComparator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public record Mismatch(Instant at, String operation, String served, String shadow) {
    }

    public record Stats(long comparisons, long mismatches, List<Mismatch> recentMismatches) {
    }

    public <T> T read(String operation, Supplier<T> primary, Supplier<T> shadow) {
        Outcome<T> served = Outcome.of(primary);
        Outcome<T> shadowed = Outcome.of(shadow);
        try {
            compare(operation, served, shadowed);
        } catch (RuntimeException e) {
            log.warn("Shadow comparison failed for {}", operation, e);
        }
        if (served.error() != null) {
            throw served.error();
        }
        return served.value();
    }

    public Stats stats() {
        return new Stats(comparisons.get(), mismatches.get(), new ArrayList<>(recentMismatches));
    }

    public void reset() {
        comparisons.set(0);
        mismatches.set(0);
        recentMismatches.clear();
    }

    private void compare(String operation, Outcome<?> served, Outcome<?> shadowed) {
        comparisons.incrementAndGet();
        if (matches(served, shadowed)) {
            return;
        }
        mismatches.incrementAndGet();
        Mismatch mismatch = new Mismatch(Instant.now(), operation, describe(served), describe(shadowed));
        recentMismatches.addFirst(mismatch);
        while (recentMismatches.size() > MAX_RECENT_MISMATCHES) {
            recentMismatches.pollLast();
        }
        log.warn("Shadow read mismatch in {}: served={} shadow={}", operation, mismatch.served(), mismatch.shadow());
    }

    private boolean matches(Outcome<?> a, Outcome<?> b) {
        if (a.error() != null || b.error() != null) {
            return a.error() != null && b.error() != null;
        }
        return toTree(a.value()).equals(NUMERIC_AWARE, toTree(b.value()));
    }

    private String describe(Outcome<?> outcome) {
        if (outcome.error() != null) {
            return outcome.error().getClass().getSimpleName() + ": " + outcome.error().getMessage();
        }
        return toTree(outcome.value()).toString();
    }

    private JsonNode toTree(Object value) {
        return objectMapper.valueToTree(value);
    }

    private record Outcome<T>(T value, RuntimeException error) {
        static <T> Outcome<T> of(Supplier<T> read) {
            try {
                return new Outcome<>(read.get(), null);
            } catch (RuntimeException e) {
                return new Outcome<>(null, e);
            }
        }
    }
}
