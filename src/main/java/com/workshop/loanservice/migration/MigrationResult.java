package com.workshop.loanservice.migration;

import java.time.LocalDateTime;
import java.util.List;

public record MigrationResult(String runId, LocalDateTime startedAt, LocalDateTime finishedAt,
                              List<EntityCounts> entities, List<MigrationIssue> issues,
                              ReconciliationReport reconciliation) {
}
