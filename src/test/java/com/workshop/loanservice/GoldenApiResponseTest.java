package com.workshop.loanservice;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.service.ReadMode;
import com.workshop.loanservice.service.ReadModeHolder;
import com.workshop.loanservice.service.ShadowReadComparator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Compares every endpoint's response with the golden JSON captured from the legacy
 * implementation (src/test/resources/golden/), in every {@link ReadMode}: MODERN, LEGACY and
 * SHADOW. In SHADOW mode the request must also record no legacy/modern mismatch.
 *
 * Structure, strings and ordering must match exactly. Numbers are compared by value
 * (285000 == 285000.00) because DECIMAL(12,2) columns carry a fixed scale that the
 * legacy string parsing did not.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GoldenApiResponseTest {

    private static final List<String> LOANS =
            List.of("LN-2019-00142", "LN-2020-00398", "LN-2018-00089", "LN-2021-00567", "LN-2017-00034");
    private static final List<String> BORROWERS =
            List.of("B-10001", "B-10002", "B-10003", "B-10004", "B-10005");

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private static final Comparator<JsonNode> NUMERIC_AWARE = (a, b) -> {
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue());
        }
        return a.equals(b) ? 0 : 1;
    };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ReadModeHolder readMode;

    @Autowired
    private ShadowReadComparator shadow;

    @AfterEach
    void restoreDefaultMode() {
        readMode.set(ReadMode.MODERN);
    }

    static Stream<Arguments> endpoints() {
        Stream<Arguments> lists = Stream.of(
                Arguments.of("/api/loans", "loans.json"),
                Arguments.of("/api/borrowers", "borrowers.json"));
        Stream<Arguments> loans = LOANS.stream()
                .map(id -> Arguments.of("/api/loans/" + id, "loan_" + id + ".json"));
        Stream<Arguments> payments = LOANS.stream()
                .map(id -> Arguments.of("/api/loans/" + id + "/payments", "payments_" + id + ".json"));
        Stream<Arguments> borrowers = BORROWERS.stream()
                .map(id -> Arguments.of("/api/borrowers/" + id, "borrower_" + id + ".json"));
        List<Arguments> all = Stream.of(lists, loans, payments, borrowers).flatMap(s -> s).toList();
        return Stream.of(ReadMode.values())
                .flatMap(mode -> all.stream().map(a -> Arguments.of(mode, a.get()[0], a.get()[1])));
    }

    @ParameterizedTest(name = "[{0}] {1} matches golden/{2}")
    @MethodSource("endpoints")
    void responseMatchesGoldenFile(ReadMode mode, String url, String goldenFile) throws Exception {
        readMode.set(mode);
        long mismatchesBefore = shadow.stats().mismatches();

        String body = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode expected;
        try (InputStream in = new ClassPathResource("golden/" + goldenFile).getInputStream()) {
            expected = MAPPER.readTree(in);
        }
        JsonNode actual = MAPPER.readTree(body);

        assertTrue(expected.equals(NUMERIC_AWARE, actual),
                () -> url + " differs from golden/" + goldenFile
                        + "\nexpected: " + expected + "\nactual:   " + actual);
        assertEquals(mismatchesBefore, shadow.stats().mismatches(),
                () -> "shadow mismatch recorded: " + shadow.stats().recentMismatches());
    }
}
