package com.workshop.loanservice.migration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Designed for removal (section 4.8): nothing outside {@code migration} uses it, and its settings live in its folder. */
class MigrationBoundaryTest {

    static final List<String> MIGRATION_ONLY_PROPERTIES = List.of("app.migration.", "app.backup.", "app.admin.",
            "app.loan-service.migration.", "app.loan-service.runtime-switch.");

    @Test
    void noCodeOutsideMigrationReferencesIt() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "main", "java"))) {
            List<Path> violations = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().contains("/loanservice/migration/"))
                    .filter(p -> read(p).contains("com.workshop.loanservice.migration"))
                    .toList();
            assertThat(violations).isEmpty();
        }
    }

    @Test
    void noTestOrTestResourceOutsideMigrationReferencesIt() throws IOException {
        List<Path> violations = new java.util.ArrayList<>();
        for (Path root : List.of(Path.of("src", "test", "java"), Path.of("src", "test", "resources"))) {
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> !p.toString().contains("/loanservice/migration/"))
                        .filter(p -> !p.startsWith(Path.of("src", "test", "resources", "migration")))
                        .filter(p -> !p.endsWith("MigrationBoundaryTest.java"))
                        .filter(p -> read(p).contains("com.workshop.loanservice.migration") || read(p).contains("MigrationRunner")
                                || MIGRATION_ONLY_PROPERTIES.stream().anyMatch(read(p)::contains))
                        .forEach(violations::add);
            }
        }
        assertThat(violations).as("removing the migration folders must not break these").isEmpty();
    }

    @Test
    void migrationSettingsAndResourcesStayInTheMigrationFolder() throws IOException {
        String main = Files.readString(Path.of("src", "main", "resources", "application.properties"));
        assertThat(main.lines().filter(l -> !l.startsWith("#"))
                .filter(l -> MIGRATION_ONLY_PROPERTIES.stream().anyMatch(l::startsWith))).isEmpty();
        assertThat(Path.of("src", "main", "resources", "migration", "migration.properties")).exists();
        assertThat(Path.of("src", "main", "resources", "migration", "sql", "reconciliation.sql")).exists();
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
