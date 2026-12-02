package com.workshop.loanservice.migration.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.migration.MigrationModeServer;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The admin page reruns the migration's own checks (I1-I11, DQ1, KL9/D4) and changes nothing. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = MigrationModeServer.PROPERTIES)
class IntegrityCheckIT extends IsolatedDatabaseTest {

    static final List<String> CHECKS = List.of("KL9-REC-TYPE", "D4-COPIED-NAMES", "I1", "I2", "I3", "I4", "I5", "I6",
            "I7", "I8", "I9", "I10", "I11", "DQ1");

    @Autowired
    ApplicationContext context;
    @Autowired
    DataSource dataSource;
    final ObjectMapper json = new ObjectMapper();

    @Test
    void allChecksPassOnTheMigratedSeedAndNothingIsWritten() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        JdbcTemplate modern = new JdbcTemplate(dataSource);
        long rowsBefore = rows(modern);
        var response = server.post("/admin/integrity/run", server.origin(), Map.of("token", server.token()));
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode result = json.readTree(response.body());
        assertThat(ids(result)).containsExactlyInAnyOrderElementsOf(CHECKS);
        assertThat(result.get("passed").asBoolean()).as(response.body()).isTrue();
        assertThat(rows(modern)).isEqualTo(rowsBefore);
        assertThat(json.readTree(server.get(server.adminPort(), "/admin/integrity").body())).isEqualTo(result);
    }

    @Test
    void aChangedAmountFailsTheChecks() throws Exception {
        MigrationModeServer server = new MigrationModeServer(context);
        JdbcTemplate modern = new JdbcTemplate(dataSource);
        String sql = "UPDATE loan_accounts SET current_balance = current_balance + ? WHERE account_number = 'LN-2019-00142'";
        modern.update(sql, new java.math.BigDecimal("0.01"));
        try {
            JsonNode result = json.readTree(server.post("/admin/integrity/run", server.origin(),
                    Map.of("token", server.token())).body());
            assertThat(result.get("passed").asBoolean()).isFalse();
            List<String> failed = new ArrayList<>();
            result.get("checks").forEach(c -> {
                if (!c.get("passed").asBoolean()) {
                    failed.add(c.get("id").asText());
                }
            });
            assertThat(failed).contains("I2", "I6");
        } finally {
            modern.update(sql, new java.math.BigDecimal("-0.01"));
        }
    }

    private static List<String> ids(JsonNode result) {
        List<String> ids = new ArrayList<>();
        result.get("checks").forEach(c -> ids.add(c.get("id").asText()));
        return ids;
    }

    private static long rows(JdbcTemplate modern) {
        return modern.queryForObject("SELECT (SELECT COUNT(*) FROM borrowers) + (SELECT COUNT(*) FROM loan_products)"
                + " + (SELECT COUNT(*) FROM loan_accounts) + (SELECT COUNT(*) FROM payments)", Long.class);
    }
}
