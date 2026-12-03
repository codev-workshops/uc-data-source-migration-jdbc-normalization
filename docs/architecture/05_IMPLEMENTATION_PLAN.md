# Loan Service Migration: Implementation Plan (Development)

**Scope:** the development work for this exercise, stories S0 to S6. Production cut-over is a separate document (`06_PRODUCTION_CUTOVER_PLAN.md`).
**Source:** the approved `00_MIGRATION_PROPOSAL.md`. Where they differ, the proposal wins and this plan is corrected.


> **Not done in this exercise:** no clean-up is performed. The `migration` package, the `legacy` code, the `LEGACY` schema, reports, logs and backups all stay in the repository. The exercise ends in the transition state with `app.loan-service.mode=modern` set. The final state is the documented target, reached only through the production cut-over plan (`06_PRODUCTION_CUTOVER_PLAN.md`, phase 6).

---

## 1. Ground rules

| Rule | Detail |
|---|---|
| Approval | No implementation before architectural approval of the proposal |
| Branches | One `feature/rakhitha/<topic>` branch per story, from `rakhitha/main` |
| Integration | Manual fast-forward into `rakhitha/main`, no merge commits; `main` is never touched |
| Isolation | Other candidates' branches are never inspected or reused |
| Legacy code | Original logic frozen (R2); files only moved, `package`/`import` lines change |
| API | Identical responses (R1), except ID1 and ID2 |
| Removability | Everything migration-only under `com.workshop.loanservice.migration` and matching `migration` resource and test folders |
| Nothing deleted | Code, reports, logs, backups and data stay in this exercise |
| Evidence | After every story: full golden replay, before/after report with payloads and diffs generated under `target/api-comparison/` (not committed; only the S0 baseline, golden files and the S4 final summary are committed); comparisons always legacy → transition → final |
| Documentation | Every decision with reasoning, alternatives and limitations goes into `docs/DATA_SOURCE_MIGRATION_NOTES.md` |
| Definition of done (every story) | Acceptance met; `./mvnw verify` green; regression report saved; `docs/CHANGELOG.md` entry; story doc in `docs/stories/`; user review before fast-forward |

## 2. Story map

```mermaid
flowchart TD
    S0["S0 Baseline capture"] --> S0B["S0B LoanOperations + legacy move"]
    S0 --> S1["S1 Modern persistence + Flyway"]
    S1 --> S2["S2 --migrate utility"]
    S0B --> S3["S3 Typed service"]
    S2 --> S3
    S3 --> S3B["S3B Parallel run + admin"]
    S3B --> S4["S4 Final regression"]
    S4 --> S4B["S4B Benchmark (on demand)"]
    S4B --> S5["S5 Notes, config, deprecation, removal check"]
    S5 --> S6["S6 Production removal + retention doc (not executed)"]
```

## 3. Stories

### S0: Baseline capture (prep for Task 4)
- **Branch:** `feature/rakhitha/s0-api-baseline`. **Depends on:** approval.
- **Work:** test-only regression harness; test profile; record 20 golden cases (status, headers, content type, body); save `docs/test-reports/00-baseline/` with the legacy data snapshot `legacy-data.sql` and manifest.
- **Acceptance:** no production code changes; 20 cases incl. two HTTP 500 and one `[]`; replay passes in `exact` mode; two runs give identical results.

### S0B: Service interface and legacy move (prep for Task 3)
- **Branch:** `feature/rakhitha/s0b-service-interface`. **Depends on:** S0.
- **Work:** `git mv` legacy entities, repositories and `LoanService` into `legacy.*`; `LoanOperations`; `LegacyLoanServiceAdapter`; `LoanServiceSelectionConfig` (`mode=legacy` only); controllers inject the interface.
- **Tests:** `LegacyCodeIntegrityTest`, `LegacyBoundaryTest`, `LegacyAdapterDelegationTest`, `LegacyPathWiringTest`.
- **Acceptance:** regression `exact`; renames show only `package`/`import` changes; unknown mode fails startup.

### S1: Modern schema, entities, repositories, data sources (Task 1)
- **Branch:** `feature/rakhitha/s1-modern-persistence`. **Depends on:** S0.
- **Work:**
  - S1.1 `flyway-core`; `db/migration/V1__create_modern_tables.sql` = `modern_tables.sql` + `payments.payment_id` (DV1) + CHECK constraints (DV5); `clean-disabled`.
  - S1.2 two data sources on one H2 file database (`LEGACY`, `MODERN`); legacy read-only.
  - S1.3 typed entities (`LocalDate`, `BigDecimal`, `Long`, `Boolean`), enums, JPA relationships.
  - S1.4 repositories (`findByExternalId`, `findByAccountNumber`, payments by loan sorted `payment_date DESC`, payment ID).
  - S1.5 legacy wiring test extended.
- **Tests:** `SchemaConformanceTest`, `CheckConstraintTest`, Flyway version/checksum tests, `LegacyModeWithoutMigrationTest` (from S2).
- **Acceptance:** schema equals the specification plus approved deviations only; regression `exact` (legacy still serves).

### S2: Migration utility (Task 2)
- **Branch:** `feature/rakhitha/s2-migration`. **Depends on:** S1.
- **Work:**
  - S2.0 backup, manifest and restore (nothing writes without a backup).
  - S2.1 strict `LegacyValueParser`, `LegacyCodeMapper` (reject, never default).
  - S2.2 `LegacyToModernMigrationService`, `MigrationReport`, `MappingCoverageTest`.
  - S2.3 `MigrationReconciliation` (I1–I11, DQ1), `reconciliation.sql`, `MigrationRunner` (`--migrate`, exit 0/1), `PaymentIdAssigner`, `MigrationChangeLog`, `MigrationAuditLogConfig` (`logs/migration-audit.log`), schema-version check, empty-`MODERN` startup check, `MigrationBoundaryTest`.
  - S2.4 `expected-modern-rows.json` and edge-case tests (malformed, duplicates, unknown codes, nulls, orphans, child-of-rejected, ID collisions).
- **Acceptance:**
  - 5/5/5/10 migrated, every field equals the expected file;
  - all 10 payment IDs derived; identity restarts at `2025120006`;
  - second run inserts nothing; exit 1 on a planted failure; restore test passes;
  - **`CleanMigrationGateIT` (R4):** zero rejections on test data; change log only summary counts and baseline `DATA_QUALITY` lines;
  - seed evidence committed to `docs/test-reports/02-migration/` (report, change log, log, manifest);
  - regression `exact` in `mode=legacy`.

### S3: Typed service (Task 3)
- **Branch:** `feature/rakhitha/s3-modern-service`. **Depends on:** S0B, S1, S2.
- **Work:** new `service.LoanService` on modern repositories; labels and "Unknown" only at output; unit tests for enum-to-label and date formatting.
- **Acceptance:** `mode=modern` regression `approved` (ID1/ID2 only); original `LoanService` unchanged; no parsing in the service (`LegacyBoundaryTest`).

### S3B: Parallel run, runtime switch, admin page
- **Branch:** `feature/rakhitha/s3b-parallel-run`. **Depends on:** S3.
- **Work:** `migration.parallelrun` (`MigrationLoanService`, `MigrationRoute`, holder, comparator, metrics); `migration.admin` (loopback 8081 connector, Origin/token filter, controller, `IntegrityCheckRunner`, page); `migration.properties` via optional import.
- **Stages (one running app, then restart):** `LEGACY_ONLY` → `BOTH_RETURN_LEGACY` → `BOTH_RETURN_MODERN` → `MODERN_ONLY` → `mode=modern`; report per stage generated under `target/api-comparison/`.
- **Acceptance:** all stages pass; zero `MIGRATION_DISCREPANCY` (R3, `DiscrepancyGateIT`); side not returned never affects the response; switch back to `mode=legacy` gives exact baseline; `MigrationRouteRuntimeIT`, `AdminAccessIT`, `IntegrityCheckIT`, `DiscrepancyLoggingTest` pass.

### S4: Final regression (Task 4)
- **Branch:** `feature/rakhitha/s4-regression-report`. **Depends on:** S3B.
- **Work:** `EndpointCoverageTest` (every endpoint has golden cases, with a known and an unknown id); every approved difference has a reason and a proposal entry; final summary `docs/test-reports/04-final/README.md` (no payloads); remove the per-story report folders.
- **Acceptance:** all 20 cases `IDENTICAL` in `mode=legacy`; `IDENTICAL` or ID1/ID2-only in `migration`/`modern`; `allowed-differences.json` holds only ID1 and ID2; R1–R3 pass.

### S4B: Performance benchmark (bonus B3)
- **Branch:** `feature/rakhitha/s4b-performance`. **Depends on:** S4.
- **Work:** `PerfDataGenerator` writes legacy-format rows; the same utility migrates them; `-Pperformance` only; tiers small (24,000 payments, default) and medium (120,000); 30 measured runs.
- **Acceptance:** zero rejections and I1–I11/DQ1 pass on generated data before measuring; report with environment details in `docs/test-reports/`.
- **Done (S4B):** `perf.PerfDataGenerator`, `perf.SchemaPerformanceBenchmarkTest` (V1/V2/V3, Q1–Q4), `perf/legacy-indexes.sql`; `PerfDataGeneratorTest` and `PerfDataMigrationIT` in the default build. The benchmark found the C15 API break (blank and padded text); fixed with `NullableFieldContractIT`. Report: `docs/test-reports/04b-performance/README.md`.

### S5: Documentation and cleanup (Task 5)
- **Branch:** `feature/rakhitha/s5-docs-cleanup`. **Depends on:** S4B.
- **Work:** `docs/DATA_SOURCE_MIGRATION_NOTES.md` (all ADRs with reasoning, TD1, AS1, DV1–DV5, ID1–ID2, KL3–KL9, R1–R4, DQ1, rejection policy, data-quality baseline, production blockers, seed evidence, retention, performance recommendations); `application.properties` pointing to modern (`mode=modern`); legacy classes `@Deprecated`; removal check on a scratch branch (not merged).
- **Acceptance:** `MigrationNotesCompletenessTest`; full suite and regression; golden replay `exact` in `mode=legacy`; removal check result in `docs/test-reports/05-final/`.
- **Done (S5):** the notes, `mode=modern`, `@Deprecated` on the 12 `legacy.*` classes, `MigrationNotesCompletenessTest`, `Task5ConfigurationTest`. The removal check found migration-only tests outside the migration folders and a silent `--migrate` exit 0; both fixed (tests moved, `golden/modern-seed-data.sql` checked by `ModernSeedFixtureIT`, `--migrate` exits 1 without the package). Details: `docs/stories/S5-docs-cleanup.md`.

### S6: Production removal and retention (documented only)
- **Branch:** `feature/rakhitha/s6-production-removal-doc`. **Depends on:** S5.
- **Work:** "Production removal and retention" section in the notes, linked from the changelog, pointing to `06_PRODUCTION_CUTOVER_PLAN.md`.
- **Acceptance:** section exists; removal step backed by the S5 removal check; nothing deleted.
- **Done (S6):** notes section 17: step 0 (R4 gate), step 1 (migration code), step 2 (legacy), retention table; cut-over plan phase 6 points to it. Only `docs/` changed. Details: `docs/stories/S6-production-removal-doc.md`. Changed after S6: the migration code is kept through the rollback window and removed just before legacy; a rollback is followed by a re-migration from an empty `MODERN` (notes 17.2).

## 4. Test inventory (by story)

| Story | Key tests |
|---|---|
| S0 | Golden harness (exact) |
| S0B | `LegacyCodeIntegrityTest`, `LegacyBoundaryTest`, `LegacyAdapterDelegationTest`, `LegacyPathWiringTest` |
| S1 | `SchemaConformanceTest`, `CheckConstraintTest`, Flyway version/checksum |
| S2 | Parser/mapper units, `MappingCoverageTest`, `PaymentIdAssigner` tests, backup/restore, edge cases, `LegacyModeWithoutMigrationTest`, `MigrationBoundaryTest`, `CleanMigrationGateIT` |
| S3 | Mapping units, regression `approved` |
| S3B | `MigrationRouteRuntimeIT`, `AdminAccessIT`, `IntegrityCheckIT`, `DiscrepancyLoggingTest`, `DiscrepancyGateIT` |
| S4 | Full regression in all modes |
| S4B | `SchemaPerformanceBenchmarkTest` (on demand) |
| S5 | `MigrationNotesCompletenessTest`, removal check |

## 5. Approval points

| After | User decision |
|---|---|
| Proposal | Architectural approval to start S0 |
| Each story | Review of report and diff before fast-forward into `rakhitha/main` |
| S2 | Review of the committed seed migration evidence and change log |
| S3B | Review of stage reports before S4 |
| S5 | Review of the migration notes |

## 6. Risks during development

| Risk | Mitigation |
|---|---|
| Hidden behaviour change | Golden replay after every story; legacy replay must stay exact |
| Legacy logic accidentally changed | `LegacyCodeIntegrityTest` against `main` |
| Migration-only code leaks into production code | `MigrationBoundaryTest` |
| Schema drift from the specification | `SchemaConformanceTest`, Flyway checksums |
| Test data hides defects | Edge-case rows added in S2.4; zero-rejection rule on all test data |
