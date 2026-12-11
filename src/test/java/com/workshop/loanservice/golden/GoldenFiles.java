package com.workshop.loanservice.golden;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Catalog of golden files captured from the legacy datasource (Phase 0 baseline)
 * and helpers to read/write them without losing BigDecimal scale (e.g. "4.750").
 */
public final class GoldenFiles {

    public static final Path SOURCE_DIR = Path.of("src", "test", "resources", "golden");

    public static final List<String> LOAN_IDS = List.of(
            "LN-2019-00142", "LN-2020-00398", "LN-2018-00089", "LN-2021-00567", "LN-2017-00034");

    public static final List<String> BORROWER_IDS = List.of(
            "B-10001", "B-10002", "B-10003", "B-10004", "B-10005");

    public static final ObjectMapper MAPPER = new ObjectMapper()
            .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private GoldenFiles() {
    }

    /** Golden file name to the API path that produces it, covering all 5 endpoints. */
    public static Map<String, String> endpoints() {
        Map<String, String> endpoints = new LinkedHashMap<>();
        endpoints.put("loans.json", "/api/loans");
        LOAN_IDS.forEach(id -> endpoints.put("loan-" + id + ".json", "/api/loans/" + id));
        LOAN_IDS.forEach(id -> endpoints.put("payments-" + id + ".json", "/api/loans/" + id + "/payments"));
        endpoints.put("borrowers.json", "/api/borrowers");
        BORROWER_IDS.forEach(id -> endpoints.put("borrower-" + id + ".json", "/api/borrowers/" + id));
        return endpoints;
    }

    public static JsonNode parse(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode read(String fileName) {
        try (InputStream in = GoldenFiles.class.getResourceAsStream("/golden/" + fileName)) {
            if (in == null) {
                throw new IllegalStateException("Missing golden file: " + fileName);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void write(String fileName, String json) {
        try {
            Files.createDirectories(SOURCE_DIR);
            String pretty = MAPPER.writeValueAsString(parse(json)) + System.lineSeparator();
            Files.writeString(SOURCE_DIR.resolve(fileName), pretty, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
