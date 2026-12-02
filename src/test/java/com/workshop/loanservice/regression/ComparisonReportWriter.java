package com.workshop.loanservice.regression;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Writes {@code target/api-comparison/<label>/}: summary.md, actual/ and diff/ (proposal section 7.3). */
public final class ComparisonReportWriter {

    public enum Result { IDENTICAL, FAILED }

    public record CaseResult(ApiCase apiCase, ApiResponse expected, ApiResponse actual, List<Difference> differences) {
        Result result() {
            return differences.isEmpty() ? Result.IDENTICAL : Result.FAILED;
        }
    }

    private final Path dir;

    public ComparisonReportWriter(String label) {
        this.dir = Path.of("target", "api-comparison", label);
    }

    public Path dir() {
        return dir;
    }

    public void write(String label, String mode, String strictness, List<CaseResult> results) {
        try {
            Files.createDirectories(dir.resolve("actual"));
            Files.createDirectories(dir.resolve("diff"));
            StringBuilder summary = new StringBuilder()
                    .append("# API comparison: ").append(label).append("\n\n")
                    .append("- Mode: `").append(mode).append("`\n")
                    .append("- Strictness: `").append(strictness).append("`\n")
                    .append("- Golden files: `src/test/resources/golden/api/`\n")
                    .append("- Masked volatile fields: `$.timestamp` in error bodies\n\n")
                    .append("| Case | Request | Status | Result | Differences |\n|---|---|---|---|---|\n");
            long failed = 0;
            for (CaseResult r : results) {
                String name = r.apiCase().name();
                Files.write(dir.resolve("actual").resolve(name + ".json"), r.actual().body());
                summary.append("| ").append(name).append(" | `GET ").append(r.apiCase().path()).append("` | ")
                        .append(r.actual().status()).append(" | ").append(r.result()).append(" | ")
                        .append(r.differences().size()).append(" |\n");
                if (r.result() == Result.FAILED) {
                    failed++;
                    Files.writeString(dir.resolve("diff").resolve(name + ".md"), diff(r));
                }
            }
            summary.append("\n**Total:** ").append(results.size()).append(" cases, ")
                    .append(results.size() - failed).append(" identical, ").append(failed).append(" failed.\n");
            Files.writeString(dir.resolve("summary.md"), summary.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String diff(CaseResult r) {
        StringBuilder md = new StringBuilder("# ").append(r.apiCase().name()).append("\n\n")
                .append("| Path | Category | Expected | Actual |\n|---|---|---|---|\n");
        for (Difference d : r.differences()) {
            md.append("| `").append(d.path()).append("` | ").append(d.category()).append(" | `")
                    .append(d.expected()).append("` | `").append(d.actual()).append("` |\n");
        }
        md.append("\n## Expected\n\n```json\n").append(r.expected().bodyText())
                .append("\n```\n\n## Actual\n\n```json\n").append(r.actual().bodyText()).append("\n```\n");
        return md.toString();
    }
}
