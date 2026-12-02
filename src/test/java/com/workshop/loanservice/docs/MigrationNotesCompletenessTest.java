package com.workshop.loanservice.docs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Task 5: the migration notes record every decision ID, and each ADR has its decision, alternatives and reasoning. */
class MigrationNotesCompletenessTest {

    static final Path NOTES = Path.of("docs/DATA_SOURCE_MIGRATION_NOTES.md");

    static List<String> requiredIds() {
        List<String> ids = new ArrayList<>();
        IntStream.rangeClosed(1, 20).forEach(n -> ids.add(String.format("ADR-%02d", n)));
        Stream.of("TD1", "AS1", "ID1", "ID2", "DQ1").forEach(ids::add);
        IntStream.rangeClosed(1, 5).forEach(n -> ids.add("DV" + n));
        IntStream.rangeClosed(3, 9).forEach(n -> ids.add("KL" + n));
        IntStream.rangeClosed(1, 4).forEach(n -> ids.add("R" + n));
        IntStream.rangeClosed(1, 15).forEach(n -> ids.add("C" + n));
        return ids;
    }

    @Test
    void everyDecisionIdIsRecorded() throws IOException {
        String notes = Files.readString(NOTES);
        for (String id : requiredIds()) {
            assertThat(Pattern.compile("\\b" + id + "\\b").matcher(notes).find()).as(id).isTrue();
        }
    }

    @Test
    void everyAdrHasDecisionAlternativesAndReasoning() throws IOException {
        String notes = Files.readString(NOTES);
        Matcher m = Pattern.compile("(?m)^### (ADR-\\d{2})\\n(.*?)(?=^#{2,3} )", Pattern.DOTALL).matcher(notes);
        List<String> found = new ArrayList<>();
        while (m.find()) {
            found.add(m.group(1));
            for (String part : List.of("**Decision.** ", "**Alternatives considered.** ", "**Why.** ")) {
                assertThat(m.group(2)).as(m.group(1) + " " + part).containsPattern(Pattern.quote(part) + "\\S");
            }
        }
        assertThat(found).containsExactlyElementsOf(requiredIds().subList(0, 20));
    }

    @Test
    void requiredSectionsExist() throws IOException {
        String notes = Files.readString(NOTES);
        for (String heading : List.of("Assumptions", "Decisions", "Deviations from the requirements",
                "Intentional differences", "Known limitations", "Production blockers", "Dropped data",
                "Data-quality baseline", "Rejection policy", "Patterns used", "How to run",
                "Production removal and retention")) {
            assertThat(notes).as(heading).containsPattern("(?m)^## \\d+\\. " + Pattern.quote(heading));
        }
    }

    @Test
    void everyKl9ColumnIsListedAsDropped() throws IOException {
        String notes = Files.readString(NOTES);
        String dropped = notes.substring(notes.indexOf("## 10. Dropped data"), notes.indexOf("## 11."));
        for (String column : List.of("CDW_BORR_MSTR.BORR_REC_TYP", "CDW_LN_ACCT.BORR_FST_NM",
                "CDW_LN_ACCT.BORR_LST_NM", "CDW_LN_ACCT.BORR_SSN_LST4")) {
            assertThat(dropped).contains(column);
        }
    }
}
