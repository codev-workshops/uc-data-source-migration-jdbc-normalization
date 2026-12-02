package com.workshop.loanservice;

import com.workshop.loanservice.regression.ApiCaseCatalog;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** mode=legacy serves the exact golden responses on a database that was never migrated (MODERN empty). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LegacyModeWithoutMigrationTest extends IsolatedDatabaseTest {

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate modern;

    @Test
    void legacyModeNeedsNoMigration() throws Exception {
        assertThat(modern.queryForObject("SELECT COUNT(*) FROM MODERN.borrowers", Long.class)).isZero();
        assertThat(modern.queryForObject("SELECT COUNT(*) FROM MODERN.payments", Long.class)).isZero();
        HttpClient client = HttpClient.newHttpClient();
        for (var apiCase : ApiCaseCatalog.all()) {
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + apiCase.path()))
                    .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString());
            String golden = Files.readString(Path.of("src/test/resources/golden/api", apiCase.name() + ".body.json"));
            assertThat(response.body().replaceAll("\"timestamp\":\"[^\"]*\"", "T"))
                    .as(apiCase.name()).isEqualTo(golden.replaceAll("\"timestamp\":\"[^\"]*\"", "T"));
        }
    }
}
