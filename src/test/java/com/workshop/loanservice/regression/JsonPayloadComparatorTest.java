package com.workshop.loanservice.regression;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class JsonPayloadComparatorTest {

    private final JsonPayloadComparator comparator = new JsonPayloadComparator();

    @Test
    void identicalResponsesHaveNoDifferences() {
        assertThat(comparator.compare(ok("{\"a\":1,\"b\":[1,2]}"), ok("{\"a\":1,\"b\":[1,2]}"))).isEmpty();
    }

    @Test
    void detectsStatusAndHeaderChanges() {
        ApiResponse expected = ok("[]");
        TreeMap<String, String> headers = new TreeMap<>(expected.headers());
        headers.put("content-type", "text/plain");
        ApiResponse actual = new ApiResponse(500, headers, expected.body());
        assertThat(categories(expected, actual))
                .containsExactly(DifferenceCategory.STATUS_CHANGED, DifferenceCategory.HEADER_CHANGED);
    }

    @Test
    void detectsMissingAndExtraFields() {
        assertThat(comparator.compare(ok("{\"a\":1,\"b\":2}"), ok("{\"a\":1,\"c\":2}")))
                .extracting(Difference::path, Difference::category)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("$.b", DifferenceCategory.MISSING_FIELD),
                        org.assertj.core.groups.Tuple.tuple("$.c", DifferenceCategory.EXTRA_FIELD));
    }

    @Test
    void detectsValueTypeAndNullChanges() {
        assertThat(categories(ok("{\"a\":\"x\"}"), ok("{\"a\":\"y\"}"))).containsExactly(DifferenceCategory.VALUE_CHANGED);
        assertThat(categories(ok("{\"a\":\"1\"}"), ok("{\"a\":1}"))).containsExactly(DifferenceCategory.TYPE_CHANGED);
        assertThat(categories(ok("{\"a\":null}"), ok("{\"a\":[]}"))).containsExactly(DifferenceCategory.VALUE_CHANGED);
    }

    @Test
    void separatesScaleOnlyFromValueChanges() {
        assertThat(categories(ok("{\"a\":285000}"), ok("{\"a\":285000.00}")))
                .containsExactly(DifferenceCategory.NUMERIC_SCALE_ONLY);
        assertThat(categories(ok("{\"a\":1.10}"), ok("{\"a\":1.11}"))).containsExactly(DifferenceCategory.VALUE_CHANGED);
    }

    @Test
    void detectsReorderedArrays() {
        assertThat(comparator.compare(ok("[{\"id\":1},{\"id\":2}]"), ok("[{\"id\":2},{\"id\":1}]")))
                .extracting(Difference::path, Difference::category)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("$", DifferenceCategory.ORDER_CHANGED));
    }

    @Test
    void detectsFieldOrderChangeThroughRawBytes() {
        assertThat(categories(ok("{\"a\":1,\"b\":2}"), ok("{\"b\":2,\"a\":1}")))
                .containsExactly(DifferenceCategory.RAW_FORMAT_CHANGED);
    }

    @Test
    void masksTimestampInErrorBodiesOnly() {
        String e = "{\"timestamp\":\"2026-01-01T00:00:00.000+00:00\",\"status\":500}";
        String a = "{\"timestamp\":\"2026-12-02T10:00:00.000+00:00\",\"status\":500}";
        assertThat(comparator.compare(response(500, e), response(500, a))).isEmpty();
        assertThat(categories(ok(e), ok(a))).containsExactly(DifferenceCategory.VALUE_CHANGED);
    }

    private List<DifferenceCategory> categories(ApiResponse expected, ApiResponse actual) {
        return comparator.compare(expected, actual).stream().map(Difference::category).toList();
    }

    private static ApiResponse ok(String body) {
        return response(200, body);
    }

    private static ApiResponse response(int status, String body) {
        TreeMap<String, String> headers = new TreeMap<>();
        headers.put("content-type", "application/json");
        return new ApiResponse(status, headers, body.getBytes(StandardCharsets.UTF_8));
    }
}
