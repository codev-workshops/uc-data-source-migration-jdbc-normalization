package com.workshop.loanservice.regression;

import com.workshop.loanservice.support.GitInfo;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Golden API regression over real HTTP (proposal section 7.3).
 * <ul>
 *   <li>{@code -Dgolden.mode=record}: S0 only; writes the golden files and refuses to overwrite them.</li>
 *   <li>default ({@code compare}): replays every case and writes {@code target/api-comparison/<label>/}.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiRegressionIT extends IsolatedDatabaseTest {

    static final Map<String, String> REQUEST_HEADERS = Map.of("Accept", "application/json");
    /** Headers that change on every response or describe the connection, not the API. */
    static final Set<String> VOLATILE_HEADERS = Set.of("date", "keep-alive", "connection");

    private static final String MODE = System.getProperty("golden.mode", "compare");
    private static final String STRICTNESS = System.getProperty("golden.strict", "exact");
    private static final String LABEL = System.getProperty("comparison.label", "local");
    private static final boolean OVERWRITE = Boolean.getBoolean("golden.overwrite");

    private static final GoldenStore GOLDEN = new GoldenStore(GoldenStore.DEFAULT_DIR);
    private static final JsonPayloadComparator COMPARATOR = new JsonPayloadComparator();
    private static final List<ComparisonReportWriter.CaseResult> RESULTS = new ArrayList<>();
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    int port;

    @BeforeAll
    static void checkOptions() {
        assertThat(MODE).as("golden.mode").isIn("record", "compare");
        assertThat(STRICTNESS).as("golden.strict (approved mode is added in S3)").isEqualTo("exact");
        if (MODE.equals("record") && !OVERWRITE) {
            assertThat(GOLDEN.isEmpty())
                    .as("Golden files already exist and are never re-recorded (ADR-11)")
                    .isTrue();
        }
    }

    static List<ApiCase> cases() {
        return ApiCaseCatalog.all();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void responseMatchesGolden(ApiCase apiCase) throws Exception {
        ApiResponse actual = fetch(apiCase);
        if (MODE.equals("record")) {
            GOLDEN.write(apiCase, actual, REQUEST_HEADERS, provenance());
            return;
        }
        ApiResponse expected = GOLDEN.read(apiCase);
        List<Difference> differences = COMPARATOR.compare(expected, actual);
        synchronized (RESULTS) {
            RESULTS.add(new ComparisonReportWriter.CaseResult(apiCase, expected, actual, differences));
        }
        assertThat(differences).as("Differences for %s", apiCase.name()).isEmpty();
    }

    @AfterAll
    static void writeReport() {
        if (MODE.equals("compare")) {
            new ComparisonReportWriter(LABEL).write(LABEL, MODE, STRICTNESS, RESULTS);
        }
    }

    private ApiResponse fetch(ApiCase apiCase) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + apiCase.path())).GET();
        REQUEST_HEADERS.forEach(request::header);
        HttpResponse<byte[]> response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        SortedMap<String, String> headers = new TreeMap<>();
        response.headers().map().forEach((name, values) -> {
            String key = name.toLowerCase();
            if (!VOLATILE_HEADERS.contains(key)) {
                headers.put(key, String.join(", ", values));
            }
        });
        return new ApiResponse(response.statusCode(), headers, response.body());
    }

    private static Map<String, String> provenance() {
        return Map.of(
                "recordedAt", Instant.now().toString(),
                "sourceCommit", GitInfo.headCommit(),
                "productionCodeUnchanged", String.valueOf(GitInfo.isClean("src/main")));
    }
}
