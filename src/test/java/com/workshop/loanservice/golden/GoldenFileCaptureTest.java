package com.workshop.loanservice.golden;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 0: starts the app on the LEGACY datasource and (re)captures the golden files
 * for all 5 endpoints into src/test/resources/golden/.
 *
 * Run explicitly: mvn test -Dtest=GoldenFileCaptureTest -Dgolden.capture=true
 */
@EnabledIfSystemProperty(named = "golden.capture", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.datasource.mode=legacy")
class GoldenFileCaptureTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void captureGoldenFilesFromLegacyDatasource() {
        GoldenFiles.endpoints().forEach((file, path) -> {
            ResponseEntity<String> response = rest.getForEntity(path, String.class);
            assertThat(response.getStatusCode()).as(path).isEqualTo(HttpStatus.OK);
            GoldenFiles.write(file, response.getBody());
        });
    }

    /** Records the pre-migration not-found behavior (HTTP 500) for the baseline document. */
    @Test
    void captureLegacyNotFoundBaseline() {
        StringBuilder out = new StringBuilder("[");
        for (String path : new String[]{"/api/loans/UNKNOWN", "/api/borrowers/UNKNOWN", "/api/loans/UNKNOWN/payments"}) {
            ResponseEntity<String> response = rest.getForEntity(path, String.class);
            com.fasterxml.jackson.databind.node.ObjectNode body =
                    (com.fasterxml.jackson.databind.node.ObjectNode) GoldenFiles.MAPPER.createObjectNode();
            body.put("path", path);
            body.put("httpStatus", response.getStatusCode().value());
            com.fasterxml.jackson.databind.JsonNode parsed = GoldenFiles.parse(response.getBody());
            if (parsed.isObject()) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) parsed).remove("timestamp");
            }
            body.set("body", parsed);
            out.append(out.length() > 1 ? "," : "").append(body);
        }
        GoldenFiles.write("baseline-not-found-legacy.json", out.append("]").toString());
    }
}
