package com.workshop.loanservice.integrity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Task 3: the modern service does no string-to-type parsing and does not touch legacy code. */
class ModernServiceBoundaryTest {

    @Test
    void modernServiceHasNoParsing() throws IOException {
        String source = Files.readString(Path.of("src/main/java/com/workshop/loanservice/service/LoanService.java"));
        assertThat(source).doesNotContain("parse", "new BigDecimal(", ".replace(", "valueOf(",
                "com.workshop.loanservice.legacy", "Legacy");
    }
}
