package com.workshop.loanservice.migration.parallelrun;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Compares the legacy and modern DTO results as the caller would receive them (JSON, exact decimals), with the
 * golden harness's difference categories, and approves only the rules in {@code migration/allowed-differences.json}.
 */
public class ParallelRunComparator {

    public enum Category { VALUE_CHANGED, TYPE_CHANGED, MISSING_FIELD, EXTRA_FIELD, ORDER_CHANGED, NUMERIC_SCALE_ONLY, OUTCOME_CHANGED }

    public record Difference(String path, Category category, String legacy, String modern) {
    }

    public record Rule(String id, Category category, Pattern cases, Pattern path, boolean sortedByDate) {
    }

    public record Result(List<Difference> discrepancies, List<Difference> approved, List<String> approvedBy) {
        public boolean matches() {
            return discrepancies.isEmpty();
        }
    }

    private static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    private final ObjectMapper writer;
    private final ObjectMapper reader = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();
    private final List<Rule> rules;

    public ParallelRunComparator(ObjectMapper apiMapper) {
        this.writer = apiMapper;
        this.rules = loadRules();
    }

    public List<Rule> rules() {
        return rules;
    }

    /** {@code caseName} uses the golden case names: loans-list, loan-<id>, borrowers-list, borrower-<id>, payments-<id>. */
    public Result compare(String caseName, Object legacy, Object modern) {
        JsonNode modernTree = tree(modern);
        List<Difference> all = new ArrayList<>();
        compareNodes("$", tree(legacy), modernTree, all);
        List<Difference> discrepancies = new ArrayList<>();
        List<Difference> approved = new ArrayList<>();
        List<String> approvedBy = new ArrayList<>();
        for (Difference d : all) {
            Optional<Rule> rule = rules.stream()
                    .filter(r -> r.category() == d.category())
                    .filter(r -> r.cases().matcher(caseName).matches())
                    .filter(r -> r.path().matcher(d.path()).matches())
                    .filter(r -> !r.sortedByDate() || sortedNewestFirst(modernTree))
                    .findFirst();
            if (rule.isPresent()) {
                approved.add(d);
                approvedBy.add(rule.get().id());
            } else {
                discrepancies.add(d);
            }
        }
        return new Result(discrepancies, approved, approvedBy);
    }

    private JsonNode tree(Object value) {
        try {
            return reader.readTree(writer.writeValueAsString(value));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void compareNodes(String path, JsonNode legacy, JsonNode modern, List<Difference> out) {
        if (legacy.isNull() != modern.isNull()) {
            out.add(new Difference(path, Category.VALUE_CHANGED, legacy.toString(), modern.toString()));
        } else if (legacy.getNodeType() != modern.getNodeType()) {
            out.add(new Difference(path, Category.TYPE_CHANGED, legacy.toString(), modern.toString()));
        } else if (legacy.isObject()) {
            for (Iterator<String> it = legacy.fieldNames(); it.hasNext(); ) {
                String field = it.next();
                if (!modern.has(field)) {
                    out.add(new Difference(path + "." + field, Category.MISSING_FIELD, legacy.get(field).toString(), null));
                } else {
                    compareNodes(path + "." + field, legacy.get(field), modern.get(field), out);
                }
            }
            for (Iterator<String> it = modern.fieldNames(); it.hasNext(); ) {
                String field = it.next();
                if (!legacy.has(field)) {
                    out.add(new Difference(path + "." + field, Category.EXTRA_FIELD, null, modern.get(field).toString()));
                }
            }
        } else if (legacy.isArray()) {
            compareArrays(path, legacy, modern, out);
        } else if (legacy.isNumber()) {
            if (legacy.decimalValue().compareTo(modern.decimalValue()) != 0) {
                out.add(new Difference(path, Category.VALUE_CHANGED, legacy.toString(), modern.toString()));
            } else if (!legacy.toString().equals(modern.toString())) {
                out.add(new Difference(path, Category.NUMERIC_SCALE_ONLY, legacy.toString(), modern.toString()));
            }
        } else if (!legacy.equals(modern)) {
            out.add(new Difference(path, Category.VALUE_CHANGED, legacy.toString(), modern.toString()));
        }
    }

    private void compareArrays(String path, JsonNode legacy, JsonNode modern, List<Difference> out) {
        List<Difference> elements = new ArrayList<>();
        int common = Math.min(legacy.size(), modern.size());
        for (int i = 0; i < common; i++) {
            compareNodes(path + "[" + i + "]", legacy.get(i), modern.get(i), elements);
        }
        if (legacy.size() == modern.size() && !elements.isEmpty() && sameElements(legacy, modern)) {
            out.add(new Difference(path, Category.ORDER_CHANGED, legacy.toString(), modern.toString()));
            return;
        }
        out.addAll(elements);
        for (int i = common; i < legacy.size(); i++) {
            out.add(new Difference(path + "[" + i + "]", Category.MISSING_FIELD, legacy.get(i).toString(), null));
        }
        for (int i = common; i < modern.size(); i++) {
            out.add(new Difference(path + "[" + i + "]", Category.EXTRA_FIELD, null, modern.get(i).toString()));
        }
    }

    private static boolean sameElements(JsonNode legacy, JsonNode modern) {
        List<String> l = new ArrayList<>();
        List<String> m = new ArrayList<>();
        legacy.forEach(n -> l.add(n.toString()));
        modern.forEach(n -> m.add(n.toString()));
        l.sort(null);
        m.sort(null);
        return l.equals(m);
    }

    static boolean sortedNewestFirst(JsonNode payments) {
        try {
            List<JsonNode> actual = new ArrayList<>();
            payments.forEach(actual::add);
            List<JsonNode> sorted = new ArrayList<>(actual);
            sorted.sort(Comparator.comparing((JsonNode p) -> LocalDate.parse(p.get("paymentDate").asText(), API_DATE))
                    .thenComparing(p -> p.get("paymentId").asText()).reversed());
            return sorted.equals(actual);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private List<Rule> loadRules() {
        try (InputStream in = getClass().getResourceAsStream("/migration/allowed-differences.json")) {
            List<Rule> loaded = new ArrayList<>();
            for (JsonNode r : reader.readTree(in).get("rules")) {
                loaded.add(new Rule(r.get("id").asText(), Category.valueOf(r.get("category").asText()),
                        Pattern.compile(r.get("cases").asText()), Pattern.compile(r.get("path").asText()),
                        r.path("requireSortedByPaymentDateDesc").asBoolean(false)));
            }
            return List.copyOf(loaded);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
