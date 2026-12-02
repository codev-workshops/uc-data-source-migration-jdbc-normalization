package com.workshop.loanservice.migration.utility;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Verified H2 {@code SCRIPT} backups of LEGACY and MODERN, and the L2 restore of MODERN (section 4.7). */
public class DatabaseBackupService {

    static final List<String> MODERN_TABLES = List.of("borrowers", "loan_products", "loan_accounts", "payments");

    private final JdbcTemplate legacyJdbc;
    private final JdbcTemplate modernJdbc;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public DatabaseBackupService(JdbcTemplate legacyJdbc, JdbcTemplate modernJdbc) {
        this.legacyJdbc = legacyJdbc;
        this.modernJdbc = modernJdbc;
    }

    public BackupManifest backup(Path root, String runId) throws IOException {
        Path dir = root.resolve(runId).toAbsolutePath();
        Files.createDirectories(dir);
        Map<String, BackupManifest.FileEntry> files = new LinkedHashMap<>();
        files.put("legacy.sql", script(legacyJdbc, dir.resolve("legacy.sql"), "LEGACY"));
        files.put("modern.sql", script(modernJdbc, dir.resolve("modern.sql"), "MODERN"));
        BackupManifest manifest = new BackupManifest(runId, Instant.now().toString(),
                Objects.requireNonNullElse(System.getenv("GIT_COMMIT"), "unknown"),
                modernJdbc.queryForObject("SELECT H2VERSION()", String.class), dir.toString(), files,
                LegacySnapshot.take(legacyJdbc), modernCounts());
        json.writeValue(dir.resolve("manifest.json").toFile(), manifest);
        return verify(dir);
    }

    /** Every file exists, is not empty and matches its hash. */
    public BackupManifest verify(Path dir) throws IOException {
        BackupManifest manifest = json.readValue(dir.resolve("manifest.json").toFile(), BackupManifest.class);
        for (Map.Entry<String, BackupManifest.FileEntry> file : manifest.files().entrySet()) {
            Path path = dir.resolve(file.getKey());
            if (!Files.isRegularFile(path) || Files.size(path) == 0
                    || !LegacySnapshot.sha256(Files.readAllBytes(path)).equals(file.getValue().sha256())) {
                throw new IOException("backup file " + path + " is missing, empty or does not match its hash");
            }
        }
        return manifest;
    }

    /** L2: empties MODERN only, loads {@code modern.sql} and checks the row counts against the manifest. */
    public BackupManifest restore(Path dir) throws IOException {
        BackupManifest manifest = verify(dir.toAbsolutePath());
        for (String table : modernJdbc.queryForList("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES"
                + " WHERE TABLE_SCHEMA = 'MODERN' AND TABLE_TYPE = 'BASE TABLE'", String.class)) {
            modernJdbc.execute("DROP TABLE IF EXISTS MODERN.\"" + table + "\" CASCADE");
        }
        modernJdbc.execute("RUNSCRIPT FROM '" + quote(dir.toAbsolutePath().resolve("modern.sql")) + "'");
        if (!modernCounts().equals(manifest.modernCounts())) {
            throw new IOException("restored row counts " + modernCounts() + " differ from the manifest " + manifest.modernCounts());
        }
        return manifest;
    }

    Map<String, Long> modernCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        MODERN_TABLES.forEach(t -> counts.put(t, modernJdbc.queryForObject("SELECT COUNT(*) FROM MODERN." + t, Long.class)));
        return counts;
    }

    private BackupManifest.FileEntry script(JdbcTemplate jdbc, Path file, String schema) throws IOException {
        jdbc.execute("SCRIPT NOPASSWORDS NOSETTINGS TO '" + quote(file) + "' SCHEMA " + schema);
        return new BackupManifest.FileEntry(LegacySnapshot.sha256(Files.readAllBytes(file)), Files.size(file));
    }

    private static String quote(Path path) {
        return path.toString().replace("'", "''");
    }
}
