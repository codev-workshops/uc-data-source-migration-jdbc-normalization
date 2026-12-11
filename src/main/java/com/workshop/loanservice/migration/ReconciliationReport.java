package com.workshop.loanservice.migration;

import java.util.List;

/**
 * @param passed    every check passed: no data loss (each legacy row is migrated or quarantined), sums match,
 *                  zero orphans, audit coverage complete, spot-checks match
 * @param fullMatch {@code passed} and nothing was quarantined, i.e. a 100% legacy/modern match
 */
public record ReconciliationReport(String runId, boolean passed, boolean fullMatch, int quarantinedRows,
                                   List<ReconciliationCheck> checks) {
}
