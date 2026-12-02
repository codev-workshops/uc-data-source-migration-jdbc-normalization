package com.workshop.loanservice.regression;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.workshop.loanservice.support.GitInfo;
import com.workshop.loanservice.support.Hashing;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The data-level "before" record (proposal section 4.7): row counts, amount totals and a content
 * hash per legacy table. {@code -Dbaseline.snapshot=record} writes the snapshot and manifest; the
 * default run checks the legacy data still matches the manifest.
 */
@SpringBootTest
class LegacyDataBaselineIT extends IsolatedDatabaseTest {

    static final Path BASELINE_DIR = Path.of("docs", "test-reports", "00-baseline");
    static final Path MANIFEST = BASELINE_DIR.resolve("legacy-data.manifest.json");
    static final Path SNAPSHOT = BASELINE_DIR.resolve("legacy-data.sql");

    record LegacyTable(String name, String key, List<String> amountColumns) {
    }

    static final List<LegacyTable> TABLES = List.of(
            new LegacyTable("CDW_BORR_MSTR", "BORR_ID", List.of("BORR_ANN_INCM")),
            new LegacyTable("CDW_LN_PROD", "PROD_CD", List.of("PROD_MIN_AMT", "PROD_MAX_AMT")),
            new LegacyTable("CDW_LN_ACCT", "LN_ACCT_NBR",
                    List.of("LN_ORIG_AMT", "LN_CURR_BAL", "LN_PMT_AMT", "LN_ESCROW_BAL", "PROP_APRS_VAL")),
            new LegacyTable("CDW_PMT_HIST", "PMT_SEQ_NBR",
                    List.of("PMT_AMT", "PMT_PRIN_AMT", "PMT_INT_AMT", "PMT_ESCROW_AMT", "PMT_LATE_FEE")));

    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    JdbcTemplate jdbc;

    @Autowired
    void legacyJdbc(@Qualifier("legacyDataSource") DataSource legacyDataSource) {
        this.jdbc = new JdbcTemplate(legacyDataSource);
    }

    @Test
    void legacyDataMatchesBaseline() throws Exception {
        ObjectNode tables = mapper.createObjectNode();
        for (LegacyTable table : TABLES) {
            tables.set(table.name(), describe(table));
        }
        if ("record".equals(System.getProperty("baseline.snapshot"))) {
            record(tables);
        }
        JsonNode manifest = mapper.readTree(MANIFEST.toFile());
        assertThat(tables).as("Legacy data differs from the S0 baseline").isEqualTo(manifest.get("tables"));
    }

    private ObjectNode describe(LegacyTable table) throws Exception {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM " + table.name() + " ORDER BY " + table.key());
        ObjectNode node = mapper.createObjectNode();
        node.put("rowCount", rows.size());
        ObjectNode totals = node.putObject("amountTotals");
        for (String column : table.amountColumns()) {
            BigDecimal total = BigDecimal.ZERO;
            for (Map<String, Object> row : rows) {
                Object value = row.get(column);
                if (value != null && !value.toString().isBlank()) {
                    total = total.add(new BigDecimal(value.toString().trim().replace(",", "")));
                }
            }
            totals.put(column, total.toPlainString());
        }
        List<List<Object>> values = new ArrayList<>();
        rows.forEach(row -> values.add(new ArrayList<>(new LinkedHashMap<>(row).values())));
        node.put("rowsSha256", Hashing.sha256(mapper.writer().without(SerializationFeature.INDENT_OUTPUT)
                .writeValueAsString(values).getBytes(StandardCharsets.UTF_8)));
        return node;
    }

    private void record(ObjectNode tables) throws Exception {
        Files.createDirectories(BASELINE_DIR);
        jdbc.execute("SCRIPT SIMPLE NOPASSWORDS NOSETTINGS TO '" + SNAPSHOT.toAbsolutePath() + "' SCHEMA LEGACY");
        ObjectNode manifest = mapper.createObjectNode();
        manifest.put("description", "S0 legacy data baseline: row counts, amount totals and row-content hashes");
        manifest.put("recordedAt", Instant.now().toString());
        manifest.put("sourceCommit", GitInfo.headCommit());
        manifest.put("h2Version", jdbc.queryForObject("SELECT H2VERSION()", String.class));
        manifest.put("snapshotFile", SNAPSHOT.getFileName().toString());
        manifest.put("snapshotSha256", Hashing.sha256(Files.readAllBytes(SNAPSHOT)));
        manifest.set("tables", tables);
        mapper.writeValue(MANIFEST.toFile(), manifest);
    }
}
