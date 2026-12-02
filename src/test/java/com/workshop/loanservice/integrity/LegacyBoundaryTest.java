package com.workshop.loanservice.integrity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Only the {@code legacy}, {@code config} and {@code migration} packages may reference
 * {@code com.workshop.loanservice.legacy} (proposal section 7.5).
 */
class LegacyBoundaryTest {

    static final Path MAIN_SOURCES = Path.of("src", "main", "java");
    static final String BASE_PACKAGE = "com.workshop.loanservice";
    static final List<String> ALLOWED_PACKAGES = List.of("legacy", "config", "migration");
    private static final Pattern PACKAGE_LINE = Pattern.compile("^package\\s+([\\w.]+);", Pattern.MULTILINE);
    private static final String LEGACY_REFERENCE = BASE_PACKAGE + ".legacy.";

    @Test
    void onlyAllowedPackagesReferenceLegacyCode() {
        assertThat(violations(MAIN_SOURCES)).isEmpty();
    }

    @Test
    void detectsLegacyReferenceOutsideAllowedPackages(@TempDir Path root) throws IOException {
        write(root, "controller/Bad.java", "package com.workshop.loanservice.controller;\n"
                + "import com.workshop.loanservice.legacy.service.LoanService;\nclass Bad {}\n");
        write(root, "dto/AlsoBad.java", "package com.workshop.loanservice.dto;\n"
                + "class AlsoBad { com.workshop.loanservice.legacy.entity.LegacyBorrower b; }\n");
        write(root, "config/Allowed.java", "package com.workshop.loanservice.config;\n"
                + "import com.workshop.loanservice.legacy.service.LoanService;\nclass Allowed {}\n");

        assertThat(violations(root)).extracting(p -> p.getFileName().toString())
                .containsExactlyInAnyOrder("Bad.java", "AlsoBad.java");
    }

    static List<Path> violations(Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        String source = read(p);
                        return !isAllowed(packageOf(source)) && source.contains(LEGACY_REFERENCE);
                    })
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean isAllowed(String packageName) {
        return ALLOWED_PACKAGES.stream().anyMatch(allowed -> {
            String prefix = BASE_PACKAGE + "." + allowed;
            return packageName.equals(prefix) || packageName.startsWith(prefix + ".");
        });
    }

    private static String packageOf(String source) {
        var matcher = PACKAGE_LINE.matcher(source);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
