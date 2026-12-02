package com.workshop.loanservice.regression;

import com.workshop.loanservice.support.GitInfo;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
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
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ApiRegressionIT extends IsolatedDatabaseTest {

    static final Map<String, String> REQUEST_HEADERS = Map.of("Accept", "application/json");
    /** Headers that change on every response or describe the connection, not the API. */
    static final Set<String> VOLATILE_HEADERS = Set.of("date", "keep-alive", "connection");

    private static final String MODE = System.getProperty("golden.mode", "compare");
    protected static final String LABEL = System.getProperty("comparison.label", "local");
    private static final boolean OVERWRITE = Boolean.getBoolean("golden.overwrite");

    private static final GoldenStore GOLDEN = new GoldenStore(GoldenStore.DEFAULT_DIR);
    private static final JsonPayloadComparator COMPARATOR = new JsonPayloadComparator();
    private static final AllowedDifferences ALLOWED = AllowedDifferences.load();
    private final List<ComparisonReportWriter.CaseResult> results = new ArrayList<>();
    private final List<String> approvedLines = new ArrayList<>();
    private static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    protected int port;

    /** {@code exact} for {@code mode=legacy} (always); {@code approved} allows only ID1 and ID2. */
    protected String strictness() {
        return "exact";
    }

    protected String label() {
        return LABEL;
    }

    @BeforeAll
    void checkOptions() {
        assertThat(MODE).as("golden.mode").isIn("record", "compare");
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
        if (strictness().equals("approved")) {
            differences = withoutApproved(apiCase, expected, actual, differences);
        }
        synchronized (results) {
            results.add(new ComparisonReportWriter.CaseResult(apiCase, expected, actual, differences));
        }
        assertThat(differences).as("Differences for %s", apiCase.name()).isEmpty();
    }

    @AfterAll
    void writeReport() throws IOException {
        if (MODE.equals("compare")) {
            ComparisonReportWriter writer = new ComparisonReportWriter(label());
            writer.write(label(), MODE, strictness(), results);
            if (strictness().equals("approved")) {
                java.nio.file.Files.writeString(writer.dir().resolve("approved-differences.md"),
                        "# Approved differences (section 9B)\n\n| Case | Path | Rule | Golden | Actual |\n|---|---|---|---|---|\n"
                                + String.join("\n", approvedLines) + "\n");
            }
        }
    }

    private List<Difference> withoutApproved(ApiCase apiCase, ApiResponse expected, ApiResponse actual,
                                             List<Difference> differences) {
        List<Difference> approved = new ArrayList<>();
        List<Difference> remaining = new ArrayList<>();
        for (Difference d : differences) {
            var rule = ALLOWED.approving(apiCase, d, actual);
            if (rule.isPresent()) {
                approved.add(d);
                synchronized (approvedLines) {
                    approvedLines.add("| " + apiCase.name() + " | `" + d.path() + "` | " + rule.get().id() + " | `"
                            + d.expected() + "` | `" + d.actual() + "` |");
                }
            } else {
                remaining.add(d);
            }
        }
        boolean reordered = approved.stream().anyMatch(d -> d.category() == DifferenceCategory.ORDER_CHANGED);
        if (remaining.isEmpty() && !approved.isEmpty() && !reordered) {
            String expectedRaw = AllowedDifferences.withoutScale(expected.bodyText(), approved);
            String actualRaw = AllowedDifferences.withoutScale(actual.bodyText(), approved);
            if (!expectedRaw.equals(actualRaw)) {
                remaining.add(new Difference("$", DifferenceCategory.RAW_FORMAT_CHANGED, expectedRaw, actualRaw));
            }
        }
        return remaining;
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
