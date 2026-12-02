package com.workshop.loanservice.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Task 5: the application points at the modern schema, and every legacy class is flagged as deprecated. */
class Task5ConfigurationTest {

    @Test
    void applicationDefaultsToModernMode() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            properties.load(in);
        }
        assertThat(properties.getProperty("app.loan-service.mode")).isEqualTo("modern");
        assertThat(properties.getProperty("spring.datasource.url")).contains("SET SCHEMA MODERN");
    }

    @Test
    void everyLegacyClassIsDeprecated() throws IOException {
        List<Path> legacy;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/workshop/loanservice/legacy"))) {
            legacy = files.filter(p -> p.toString().endsWith(".java")).toList();
        }
        assertThat(legacy).hasSize(12);
        for (Path file : legacy) {
            assertThat(Files.readAllLines(file)).as(file.toString()).contains("@Deprecated");
        }
    }
}
