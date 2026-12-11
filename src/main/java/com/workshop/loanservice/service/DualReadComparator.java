package com.workshop.loanservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compares legacy vs modern responses as JSON trees and logs every difference with a
 * {@code DUAL-READ DIFF} prefix. Numbers compare by value (285000 == 285000.00).
 */
@Component
public class DualReadComparator {

    private static final Logger log = LoggerFactory.getLogger(DualReadComparator.class);
    private static final int MAX_DIFFS_LOGGED = 20;

    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicLong comparisons = new AtomicLong();
    private final AtomicLong mismatches = new AtomicLong();

    /** @return the differences (empty when the responses match) */
    public List<String> compare(String operation, Object legacy, Object modern) {
        comparisons.incrementAndGet();
        List<String> diffs = new ArrayList<>();
        diff("$", mapper.valueToTree(unwrap(legacy)), mapper.valueToTree(unwrap(modern)), diffs);
        if (diffs.isEmpty()) {
            log.debug("DUAL-READ MATCH {}", operation);
        } else {
            mismatches.incrementAndGet();
            log.warn("DUAL-READ DIFF {}: {} difference(s): {}", operation, diffs.size(),
                    diffs.subList(0, Math.min(diffs.size(), MAX_DIFFS_LOGGED)));
        }
        return diffs;
    }

    public long comparisons() {
        return comparisons.get();
    }

    public long mismatches() {
        return mismatches.get();
    }

    private static Object unwrap(Object value) {
        return value instanceof Optional<?> optional ? optional.orElse(null) : value;
    }

    private static void diff(String path, JsonNode legacy, JsonNode modern, List<String> diffs) {
        if (legacy.isNumber() && modern.isNumber()) {
            if (legacy.decimalValue().compareTo(modern.decimalValue()) != 0) {
                diffs.add(path + ": legacy=" + legacy + " modern=" + modern);
            }
        } else if (legacy.isObject() && modern.isObject()) {
            Set<String> fields = new LinkedHashSet<>();
            legacy.fieldNames().forEachRemaining(fields::add);
            modern.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                diff(path + "." + field, legacy.path(field), modern.path(field), diffs);
            }
        } else if (legacy.isArray() && modern.isArray()) {
            if (legacy.size() != modern.size()) {
                diffs.add(path + ": legacy size=" + legacy.size() + " modern size=" + modern.size());
            }
            Iterator<JsonNode> l = legacy.elements();
            Iterator<JsonNode> m = modern.elements();
            for (int i = 0; l.hasNext() && m.hasNext(); i++) {
                diff(path + "[" + i + "]", l.next(), m.next(), diffs);
            }
        } else if (!legacy.equals(modern)) {
            diffs.add(path + ": legacy=" + legacy + " modern=" + modern);
        }
    }
}
