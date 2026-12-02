package com.workshop.loanservice.regression;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * Golden files: {@code <case>.body.json} holds the exact bytes received, {@code <case>.meta.json}
 * holds the request, status and stable headers. Recorded once in S0 and never re-recorded (ADR-11).
 */
public final class GoldenStore {

    public static final Path DEFAULT_DIR = Path.of("src", "test", "resources", "golden", "api");

    private final Path dir;
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public GoldenStore(Path dir) {
        this.dir = dir;
    }

    public boolean isEmpty() {
        try (var files = Files.list(dir)) {
            return files.findAny().isEmpty();
        } catch (IOException e) {
            return true;
        }
    }

    public void write(ApiCase apiCase, ApiResponse response, Map<String, String> requestHeaders,
                      Map<String, String> provenance) {
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(apiCase.name() + ".body.json"), response.body());
            ObjectNode meta = mapper.createObjectNode();
            meta.put("case", apiCase.name());
            meta.put("method", "GET");
            meta.put("path", apiCase.path());
            meta.set("requestHeaders", mapper.valueToTree(new TreeMap<>(requestHeaders)));
            meta.put("status", response.status());
            meta.set("headers", mapper.valueToTree(response.headers()));
            meta.set("provenance", mapper.valueToTree(new TreeMap<>(provenance)));
            mapper.writeValue(dir.resolve(apiCase.name() + ".meta.json").toFile(), meta);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ApiResponse read(ApiCase apiCase) {
        try {
            byte[] body = Files.readAllBytes(dir.resolve(apiCase.name() + ".body.json"));
            JsonNode meta = mapper.readTree(dir.resolve(apiCase.name() + ".meta.json").toFile());
            TreeMap<String, String> headers = new TreeMap<>();
            meta.get("headers").fields().forEachRemaining(e -> headers.put(e.getKey(), e.getValue().asText()));
            return new ApiResponse(meta.get("status").asInt(), headers, body);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing golden file for " + apiCase.name(), e);
        }
    }
}
