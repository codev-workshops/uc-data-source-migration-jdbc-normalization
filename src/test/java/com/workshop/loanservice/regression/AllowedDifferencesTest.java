package com.workshop.loanservice.regression;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class AllowedDifferencesTest {

    private final AllowedDifferences allowed = AllowedDifferences.load();
    private final JsonPayloadComparator comparator = new JsonPayloadComparator();

    @Test
    void onlyId1AndId2AreApproved() {
        assertThat(allowed.rules()).extracting(AllowedDifferences.Rule::id).containsExactly("ID1", "ID2");
    }

    @Test
    void everyApprovedDifferenceIsJustifiedAndDocumented() throws java.io.IOException {
        String proposal = java.nio.file.Files.readString(java.nio.file.Path.of("docs/architecture/00_MIGRATION_PROPOSAL.md"));
        assertThat(allowed.rules()).allSatisfy(rule -> {
            assertThat(rule.reason()).as(rule.id() + " reason").isNotBlank();
            assertThat(proposal).as(rule.id() + " in the proposal").contains("**" + rule.id());
        });
    }

    @Test
    void id1AllowsOnlyTheScaleOfOriginalAmount() {
        ApiCase loan = new ApiCase("loan-X", "/api/loans/X");
        assertThat(allowed.approving(loan, scale("$.originalAmount"), null)).isPresent();
        assertThat(allowed.approving(new ApiCase("borrower-B", "/b"), scale("$.loans[0].originalAmount"), null)).isPresent();
        assertThat(allowed.approving(loan, scale("$.currentBalance"), null)).isEmpty();
        assertThat(allowed.approving(loan, new Difference("$.originalAmount", DifferenceCategory.VALUE_CHANGED, "1", "2"), null)).isEmpty();
        assertThat(allowed.approving(new ApiCase("payments-X", "/p"), scale("$.originalAmount"), null)).isEmpty();
    }

    @Test
    void id2AllowsReorderingOnlyIntoNewestFirst() {
        String legacy = "[{\"paymentId\":\"P1\",\"paymentDate\":\"12/01/2025\"},{\"paymentId\":\"P2\",\"paymentDate\":\"01/15/2026\"}]";
        String modern = "[{\"paymentId\":\"P2\",\"paymentDate\":\"01/15/2026\"},{\"paymentId\":\"P1\",\"paymentDate\":\"12/01/2025\"}]";
        List<Difference> differences = comparator.compare(response(legacy), response(modern));
        assertThat(differences).extracting(Difference::category).containsExactly(DifferenceCategory.ORDER_CHANGED);
        ApiCase payments = new ApiCase("payments-X", "/p");
        assertThat(allowed.approving(payments, differences.get(0), response(modern))).isPresent();
        assertThat(allowed.approving(payments, differences.get(0), response(legacy))).isEmpty();
        assertThat(allowed.approving(new ApiCase("loans-list", "/l"), differences.get(0), response(modern))).isEmpty();
    }

    @Test
    void rawCheckStillSeesFieldOrderChangesNextToAnApprovedScale() {
        String expected = "{\"a\":1,\"originalAmount\":285000,\"b\":2.50}";
        String sameOrder = "{\"a\":1,\"originalAmount\":285000.00,\"b\":2.50}";
        String reordered = "{\"originalAmount\":285000.00,\"a\":1,\"b\":2.50}";
        List<Difference> approved = List.of(scale("$.originalAmount"));
        assertThat(AllowedDifferences.withoutScale(sameOrder, approved)).isEqualTo(AllowedDifferences.withoutScale(expected, approved));
        assertThat(AllowedDifferences.withoutScale(reordered, approved)).isNotEqualTo(AllowedDifferences.withoutScale(expected, approved));
        assertThat(AllowedDifferences.withoutScale(sameOrder, approved)).contains("\"b\":2.50");
    }

    private static Difference scale(String path) {
        return new Difference(path, DifferenceCategory.NUMERIC_SCALE_ONLY, "285000", "285000.00");
    }

    private static ApiResponse response(String body) {
        return new ApiResponse(200, new TreeMap<>(), body.getBytes(StandardCharsets.UTF_8));
    }
}
