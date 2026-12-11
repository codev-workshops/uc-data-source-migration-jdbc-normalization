package com.workshop.loanservice.api;

import com.workshop.loanservice.golden.GoldenFiles;
import com.workshop.loanservice.service.DualReadComparator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(properties = {"app.datasource.mode=dual-read", "app.migration.run-on-startup=true"})
class DualReadModeApiTest extends AbstractApiContractTest {

    @Autowired
    DualReadComparator comparator;

    @Override
    protected boolean exactNumericScale() {
        return true; // dual-read always serves the legacy response
    }

    @Test
    void legacyAndModernResponsesHaveNoDifferences() throws Exception {
        long before = comparator.comparisons();
        long mismatchesBefore = comparator.mismatches();
        for (String path : GoldenFiles.endpoints().values()) {
            mvc.perform(get(path));
        }
        mvc.perform(get("/api/loans/{id}", "LN-0000-00000"));
        assertThat(comparator.comparisons() - before).isEqualTo(GoldenFiles.endpoints().size() + 1);
        assertThat(comparator.mismatches() - mismatchesBefore).isZero();
    }
}
