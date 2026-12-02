package com.workshop.loanservice.migration.parallelrun;

import com.workshop.loanservice.migration.MigrationModeServer;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** The route changes on the next request, with no restart, and every route serves; back to legacy is exact again. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = MigrationModeServer.PROPERTIES)
class MigrationRouteRuntimeIT extends IsolatedDatabaseTest {

    static final String LOAN = "/api/loans/LN-2019-00142";

    @Autowired
    ApplicationContext context;
    @Autowired
    ParallelRunMetrics metrics;
    @LocalServerPort
    int port;

    @Test
    void switchesOnTheNextRequestWithoutRestart() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        server.switchRoute(MigrationRoute.LEGACY_ONLY);
        String legacy = server.get(port, LOAN).body();
        assertThat(legacy).contains("\"originalAmount\":285000,");

        server.switchRoute(MigrationRoute.BOTH_RETURN_MODERN);
        assertThat(server.get(port, LOAN).body()).contains("\"originalAmount\":285000.00,");

        server.switchRoute(MigrationRoute.MODERN_ONLY);
        assertThat(server.get(port, LOAN).body()).contains("\"originalAmount\":285000.00,");

        server.switchRoute(MigrationRoute.BOTH_RETURN_LEGACY);
        assertThat(server.get(port, LOAN).body()).isEqualTo(legacy);

        server.switchRoute(MigrationRoute.LEGACY_ONLY);
        assertThat(server.get(port, LOAN).body()).isEqualTo(legacy);
    }

    @Test
    void metricsArePerRouteAndSideAndReset() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        assertThat(server.post("/admin/loan-service/metrics/reset", server.origin(), java.util.Map.of("token", server.token()))
                .statusCode()).isEqualTo(200);
        server.switchRoute(MigrationRoute.BOTH_RETURN_LEGACY);
        server.get(port, "/api/loans/UNKNOWN");
        server.get(port, LOAN);
        var op = metrics.snapshot().get("BOTH_RETURN_LEGACY").get("getLoanById");
        assertThat((java.util.Map<String, Object>) op.get("legacy")).containsEntry("calls", 2L).containsEntry("errors", 1L);
        assertThat((java.util.Map<String, Object>) op.get("modern")).containsEntry("calls", 2L).containsEntry("errors", 1L);
        assertThat((java.util.Map<String, Object>) op.get("comparison")).containsEntry("matches", 2L).containsEntry("mismatches", 0L)
                .containsEntry("approvedDifferences", 1L);
        assertThat(server.get(server.adminPort(), "/admin/loan-service/metrics").body()).contains("\"mismatches\":0");
        server.switchRoute(MigrationRoute.MODERN_ONLY);
        server.get(port, LOAN);
        assertThat(metrics.snapshot().get("MODERN_ONLY").get("getLoanById")).containsOnlyKeys("modern");
        server.switchRoute(MigrationRoute.LEGACY_ONLY);
    }
}
