package com.workshop.loanservice.integrity;

import com.workshop.loanservice.support.GitInfo;
import com.workshop.loanservice.support.Hashing;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R2 guard: the frozen legacy files keep the exact content they have on {@code main}, apart from
 * {@code package}, {@code import} and {@code @Deprecated} lines (proposal section 5).
 * {@code -Dlegacy.integrity=record} writes the manifest from {@code origin/main}; S0 only.
 * {@code legacy-integrity-s0b.sha256} adds {@code LegacyLoanServiceAdapter}, recorded in S0B (proposal section 7.5).
 */
class LegacyCodeIntegrityTest {

    static final Path MANIFEST = Path.of("src", "test", "resources", "golden", "legacy-integrity.sha256");
    static final Path ADAPTER_MANIFEST = Path.of("src", "test", "resources", "golden", "legacy-integrity-s0b.sha256");
    static final List<String> FROZEN_FILES = List.of(
            "src/main/java/com/workshop/loanservice/service/LoanService.java",
            "src/main/java/com/workshop/loanservice/entity/LegacyBorrower.java",
            "src/main/java/com/workshop/loanservice/entity/LegacyLoanProduct.java",
            "src/main/java/com/workshop/loanservice/entity/LegacyLoanAccount.java",
            "src/main/java/com/workshop/loanservice/entity/LegacyPayment.java",
            "src/main/java/com/workshop/loanservice/repository/LegacyBorrowerRepository.java",
            "src/main/java/com/workshop/loanservice/repository/LegacyLoanProductRepository.java",
            "src/main/java/com/workshop/loanservice/repository/LegacyLoanAccountRepository.java",
            "src/main/java/com/workshop/loanservice/repository/LegacyPaymentRepository.java",
            "src/main/resources/schema-legacy.sql",
            "src/main/resources/data-legacy.sql");

    @Test
    void frozenLegacyFilesMatchMain() throws IOException {
        if ("record".equals(System.getProperty("legacy.integrity"))) {
            record();
        }
        List<String> lines = new ArrayList<>(Files.readAllLines(MANIFEST));
        lines.addAll(Files.readAllLines(ADAPTER_MANIFEST));
        List<String> failures = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+", 2);
            String fileName = Path.of(parts[1]).getFileName().toString();
            List<Path> found = findUnderSrcMain(fileName);
            if (found.size() != 1) {
                failures.add(parts[1] + ": expected exactly one file named " + fileName + ", found " + found);
                continue;
            }
            String actual = Hashing.sha256(normalize(Files.readAllBytes(found.get(0))));
            if (!actual.equals(parts[0])) {
                failures.add(parts[1] + ": content changed (now at " + found.get(0) + ")");
            }
        }
        assertThat(failures).as("Frozen legacy files changed").isEmpty();
    }

    static byte[] normalize(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8).replace("\r\n", "\n");
        return text.lines()
                .filter(l -> !l.startsWith("package ") && !l.startsWith("import ") && !l.trim().equals("@Deprecated"))
                .collect(Collectors.joining("\n"))
                .getBytes(StandardCharsets.UTF_8);
    }

    private static List<Path> findUnderSrcMain(String fileName) throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "main"))) {
            List<Path> found = files.filter(p -> p.getFileName().toString().equals(fileName)).toList();
            // S3 adds the modern service.LoanService; the frozen original is the one under legacy/.
            List<Path> legacy = found.stream().filter(p -> p.toString().contains("/legacy/")).toList();
            return found.size() > 1 && !legacy.isEmpty() ? legacy : found;
        }
    }

    private static void record() throws IOException {
        StringBuilder manifest = new StringBuilder()
                .append("# SHA-256 of the normalized legacy files on origin/main (package, import and @Deprecated lines removed).\n")
                .append("# Recorded once in S0 from origin/main at ").append(GitInfo.revParse("origin/main")).append(". Never edit.\n");
        for (String path : FROZEN_FILES) {
            manifest.append(Hashing.sha256(normalize(GitInfo.showFile("origin/main", path)))).append("  ").append(path).append('\n');
        }
        Files.writeString(MANIFEST, manifest.toString());
    }
}
