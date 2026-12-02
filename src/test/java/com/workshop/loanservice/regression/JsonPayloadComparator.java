package com.workshop.loanservice.regression;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Compares a response with its golden file: status, stable headers, then the JSON tree with
 * {@code BigDecimal} numbers, then the raw bytes (catches field order and formatting changes).
 */
public final class JsonPayloadComparator {

    static final String ERROR_TIMESTAMP_PATH = "$.timestamp";
    private static final Pattern RAW_ERROR_TIMESTAMP = Pattern.compile("\"timestamp\":\"[^\"]*\"");
    private static final String MASK = "\"timestamp\":\"<masked>\"";

    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();

    public List<Difference> compare(ApiResponse expected, ApiResponse actual) {
        List<Difference> differences = new ArrayList<>();
        if (expected.status() != actual.status()) {
            differences.add(new Difference("status", DifferenceCategory.STATUS_CHANGED,
                    String.valueOf(expected.status()), String.valueOf(actual.status())));
        }
        compareHeaders(expected.headers(), actual.headers(), differences);

        boolean errorBody = expected.status() >= 400;
        Set<String> volatilePaths = errorBody ? Set.of(ERROR_TIMESTAMP_PATH) : Set.of();
        List<Difference> bodyDifferences = new ArrayList<>();
        compareNodes("$", parse(expected.bodyText()), parse(actual.bodyText()), volatilePaths, bodyDifferences);
        differences.addAll(bodyDifferences);

        if (bodyDifferences.isEmpty()) {
            String expectedRaw = errorBody ? mask(expected.bodyText()) : expected.bodyText();
            String actualRaw = errorBody ? mask(actual.bodyText()) : actual.bodyText();
            if (!expectedRaw.equals(actualRaw)) {
                differences.add(new Difference("$", DifferenceCategory.RAW_FORMAT_CHANGED, expectedRaw, actualRaw));
            }
        }
        return differences;
    }

    static String mask(String body) {
        return RAW_ERROR_TIMESTAMP.matcher(body).replaceAll(MASK);
    }

    private void compareHeaders(Map<String, String> expected, Map<String, String> actual, List<Difference> out) {
        Set<String> names = new TreeSet<>(expected.keySet());
        names.addAll(actual.keySet());
        for (String name : names) {
            String e = expected.get(name);
            String a = actual.get(name);
            if (!Objects.equals(e, a)) {
                out.add(new Difference("header:" + name, DifferenceCategory.HEADER_CHANGED, e, a));
            }
        }
    }

    private JsonNode parse(String body) {
        try {
            return mapper.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Response body is not JSON: " + body, e);
        }
    }

    private void compareNodes(String path, JsonNode expected, JsonNode actual, Set<String> volatilePaths,
                              List<Difference> out) {
        if (volatilePaths.contains(path)) {
            return;
        }
        if (expected.isNull() != actual.isNull()) {
            out.add(new Difference(path, DifferenceCategory.VALUE_CHANGED, expected.toString(), actual.toString()));
            return;
        }
        if (expected.getNodeType() != actual.getNodeType()) {
            out.add(new Difference(path, DifferenceCategory.TYPE_CHANGED, expected.toString(), actual.toString()));
            return;
        }
        if (expected.isObject()) {
            compareObjects(path, expected, actual, volatilePaths, out);
        } else if (expected.isArray()) {
            compareArrays(path, expected, actual, volatilePaths, out);
        } else if (expected.isNumber()) {
            int order = expected.decimalValue().compareTo(actual.decimalValue());
            if (order != 0) {
                out.add(new Difference(path, DifferenceCategory.VALUE_CHANGED, expected.toString(), actual.toString()));
            } else if (!expected.toString().equals(actual.toString())) {
                out.add(new Difference(path, DifferenceCategory.NUMERIC_SCALE_ONLY, expected.toString(), actual.toString()));
            }
        } else if (!expected.equals(actual)) {
            out.add(new Difference(path, DifferenceCategory.VALUE_CHANGED, expected.toString(), actual.toString()));
        }
    }

    private void compareObjects(String path, JsonNode expected, JsonNode actual, Set<String> volatilePaths,
                                List<Difference> out) {
        for (Iterator<String> it = expected.fieldNames(); it.hasNext(); ) {
            String field = it.next();
            String childPath = path + "." + field;
            if (!actual.has(field)) {
                if (!volatilePaths.contains(childPath)) {
                    out.add(new Difference(childPath, DifferenceCategory.MISSING_FIELD, expected.get(field).toString(), null));
                }
            } else {
                compareNodes(childPath, expected.get(field), actual.get(field), volatilePaths, out);
            }
        }
        for (Iterator<String> it = actual.fieldNames(); it.hasNext(); ) {
            String field = it.next();
            String childPath = path + "." + field;
            if (!expected.has(field) && !volatilePaths.contains(childPath)) {
                out.add(new Difference(childPath, DifferenceCategory.EXTRA_FIELD, null, actual.get(field).toString()));
            }
        }
    }

    private void compareArrays(String path, JsonNode expected, JsonNode actual, Set<String> volatilePaths,
                               List<Difference> out) {
        List<Difference> elementDifferences = new ArrayList<>();
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            compareNodes(path + "[" + i + "]", expected.get(i), actual.get(i), volatilePaths, elementDifferences);
        }
        if (expected.size() == actual.size() && !elementDifferences.isEmpty() && sameElements(expected, actual)) {
            out.add(new Difference(path, DifferenceCategory.ORDER_CHANGED, expected.toString(), actual.toString()));
            return;
        }
        out.addAll(elementDifferences);
        for (int i = common; i < expected.size(); i++) {
            out.add(new Difference(path + "[" + i + "]", DifferenceCategory.MISSING_FIELD, expected.get(i).toString(), null));
        }
        for (int i = common; i < actual.size(); i++) {
            out.add(new Difference(path + "[" + i + "]", DifferenceCategory.EXTRA_FIELD, null, actual.get(i).toString()));
        }
    }

    private static boolean sameElements(JsonNode expected, JsonNode actual) {
        List<String> e = new ArrayList<>();
        List<String> a = new ArrayList<>();
        expected.forEach(n -> e.add(n.toString()));
        actual.forEach(n -> a.add(n.toString()));
        e.sort(null);
        a.sort(null);
        return e.equals(a);
    }
}
