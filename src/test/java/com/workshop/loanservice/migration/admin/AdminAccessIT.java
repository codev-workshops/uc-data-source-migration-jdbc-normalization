package com.workshop.loanservice.migration.admin;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.migration.MigrationModeServer;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A1-A4: admin port only, POST needs the page's Origin and the token, every attempt audited. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = MigrationModeServer.PROPERTIES)
class AdminAccessIT extends IsolatedDatabaseTest {

    static final String ROUTE = "/admin/loan-service/route";

    @Autowired
    ApplicationContext context;
    @Autowired
    AdminAudit audit;
    @LocalServerPort
    int port;

    @Test
    void adminOnlyOnTheAdminPortAndApiNeverThere() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        assertThat(server.adminPort()).isNotEqualTo(port);
        assertThat(server.get(port, ROUTE).statusCode()).isEqualTo(404);
        assertThat(server.get(port, "/admin/admin.html").statusCode()).isEqualTo(404);
        assertThat(server.get(server.adminPort(), "/api/loans").statusCode()).isEqualTo(404);
        assertThat(server.get(server.adminPort(), ROUTE).statusCode()).isEqualTo(200);
        assertThat(server.get(server.adminPort(), "/admin/admin.html").body()).contains("Loan service migration admin");
        assertThat(server.get(port, "/api/loans").statusCode()).isEqualTo(200);
    }

    @Test
    void postNeedsTheAdminOriginAndTheToken() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        String before = server.get(server.adminPort(), ROUTE).body();
        Map<String, String> noToken = Map.of("route", "MODERN_ONLY");
        Map<String, String> wrongToken = Map.of("route", "MODERN_ONLY", "token", "0".repeat(32));
        Map<String, String> good = Map.of("route", "MODERN_ONLY", "token", server.token());
        assertThat(server.post(ROUTE, null, good).statusCode()).isEqualTo(403);
        assertThat(server.post(ROUTE, "http://evil.example", good).statusCode()).isEqualTo(403);
        assertThat(server.post(ROUTE, "http://127.0.0.1:" + port, good).statusCode()).isEqualTo(403);
        assertThat(server.post(ROUTE, server.origin(), noToken).statusCode()).isEqualTo(403);
        assertThat(server.post(ROUTE, server.origin(), wrongToken).statusCode()).isEqualTo(403);
        assertThat(server.post("/admin/loan-service/metrics/reset", "http://evil.example", Map.of("token", server.token()))
                .statusCode()).isEqualTo(403);
        assertThat(server.post("/admin/integrity/run", server.origin(), Map.of()).statusCode()).isEqualTo(403);
        assertThat(server.get(server.adminPort(), ROUTE).body()).isEqualTo(before);
        assertThat(audit.recent()).filteredOn(l -> l.contains("REJECTED")).hasSizeGreaterThanOrEqualTo(7);

        assertThat(server.post(ROUTE, "http://localhost:" + server.adminPort(), good).statusCode()).isEqualTo(200);
        assertThat(audit.recent().get(0)).contains("action=ROUTE_CHANGE").contains("new=MODERN_ONLY").contains("result=OK");
        assertThat(server.post(ROUTE, server.origin(), Map.of("route", "NOPE", "token", server.token())).statusCode())
                .isEqualTo(400);
        server.switchRoute(com.workshop.loanservice.migration.parallelrun.MigrationRoute.LEGACY_ONLY);
    }

    @Test
    void noAdminWithoutTheRuntimeSwitch() {
        String db = "loandb-" + UUID.randomUUID();
        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(LoanServiceApplication.class).run(
                "--server.port=0", "--spring.profiles.active=test", "--app.loan-service.mode=migration",
                "--app.loan-service.runtime-switch.enabled=false",
                "--spring.datasource.url=" + IsolatedDatabaseTest.url(db, "MODERN"),
                "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(db, "LEGACY"))) {
            assertThat(app.getBeansOfType(AdminConfig.class)).isEmpty();
            assertThat(app.getBeansOfType(MigrationAdminController.class)).isEmpty();
        }
    }
}
