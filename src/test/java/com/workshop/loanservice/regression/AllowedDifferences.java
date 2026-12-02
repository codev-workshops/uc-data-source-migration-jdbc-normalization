package com.workshop.loanservice.regression;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** {@code golden/allowed-differences.json}: the narrow rules for the approved differences ID1 and ID2. */
final class AllowedDifferences {

    record Rule(String id, DifferenceCategory category, Pattern cases, Pattern path, boolean sortedByDate, String reason) {
    }

    private static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<Rule> rules;

    private AllowedDifferences(List<Rule> rules) {
        this.rules = rules;
    }

    static AllowedDifferences load() {
        try (InputStream in = AllowedDifferences.class.getResourceAsStream("/golden/allowed-differences.json")) {
            List<Rule> rules = new ArrayList<>();
            for (JsonNode r : JSON.readTree(in).get("rules")) {
                rules.add(new Rule(r.get("id").asText(), DifferenceCategory.valueOf(r.get("category").asText()),
                        Pattern.compile(r.get("cases").asText()), Pattern.compile(r.get("path").asText()),
                        r.path("requireSortedByPaymentDateDesc").asBoolean(false), r.get("reason").asText()));
            }
            return new AllowedDifferences(List.copyOf(rules));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    List<Rule> rules() {
        return rules;
    }

    Optional<Rule> approving(ApiCase apiCase, Difference difference, ApiResponse actual) {
        return rules.stream()
                .filter(r -> r.category() == difference.category())
                .filter(r -> r.cases().matcher(apiCase.name()).matches())
                .filter(r -> r.path().matcher(difference.path()).matches())
                .filter(r -> !r.sortedByDate() || sortedNewestFirst(actual))
                .findFirst();
    }

    static boolean sortedNewestFirst(ApiResponse response) {
        try {
            List<JsonNode> payments = new ArrayList<>();
            JSON.readTree(response.bodyText()).forEach(payments::add);
            Comparator<JsonNode> newestFirst = Comparator
                    .comparing((JsonNode p) -> LocalDate.parse(p.get("paymentDate").asText(), API_DATE))
                    .thenComparing(p -> p.get("paymentId").asText()).reversed();
            List<JsonNode> sorted = new ArrayList<>(payments);
            sorted.sort(newestFirst);
            return sorted.equals(payments);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The body with the numbers of the approved scale-only fields written without trailing zeros, so the raw
     * comparison still catches every other formatting or field-order change.
     */
    static String withoutScale(String raw, List<Difference> approved) {
        String out = raw;
        for (String field : approved.stream().filter(d -> d.category() == DifferenceCategory.NUMERIC_SCALE_ONLY)
                .map(d -> d.path().substring(d.path().lastIndexOf('.') + 1)).distinct().toList()) {
            out = Pattern.compile("(\"" + Pattern.quote(field) + "\":)(-?[0-9]+(?:\\.[0-9]+)?)").matcher(out)
                    .replaceAll(m -> m.group(1) + new java.math.BigDecimal(m.group(2)).stripTrailingZeros().toPlainString());
        }
        return out;
    }
}
