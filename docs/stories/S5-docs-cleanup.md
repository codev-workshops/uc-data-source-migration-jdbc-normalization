# S5: migration notes, modern default and removal check (Task 5)

**Branch:** `feature/rakhitha/s5-docs-cleanup` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Evidence:** `docs/test-reports/05-final/README.md`

*As a* reviewer, *I want* every decision written down, the application pointed at the modern schema and proof that the
migration code can be removed cleanly, *so that* the cut-over and the later clean-up hold no surprises.

## What changed

| Item | Change |
|---|---|
| `docs/DATA_SOURCE_MIGRATION_NOTES.md` | New: summary, R1–R4, AS1, TD1, ADR-01 to ADR-20 (decision, alternatives, why), implementation decisions, C1–C16, DV1–DV5, ID1–ID2, KL3–KL9, production blockers, dropped data (KL9), DQ1 baseline, rejection policy, patterns, how to run, evidence, performance, removal and retention |
| `application.properties` | `app.loan-service.mode=modern` |
| `legacy.*` (12 classes) | `@Deprecated` only; `LegacyCodeIntegrityTest` ignores that line |
| `application-test.properties` | Tests run `mode=legacy` unless they set a mode (the default would refuse an empty database) |
| `LoanServiceApplication` | `--migrate` exits 1 when the build has no migration utility (found by the removal check) |
| `LoanServiceApplication.withMigrationEnabled` | A restore (`--app.backup.restore-from`) skips Hibernate schema validation unless the operator set `ddl-auto`, so it still works with `mode=modern` when a modern table is damaged; a normal `--migrate` keeps the validation (Devin Review). `MigrateWithModernModeTest` drops a table and restores |
| C16 (`RowContext.key`/`reference`, mapping, checks I11, D4, DQ-B1) | Keys and references kept exactly as stored, padding logged as `KEPT_AS_STORED`; a padded key is its own record; a reference matching only after trimming is an orphan (Devin Review; Rakhitha chose option B). `NullableFieldContractIT` compares legacy and modern on padded and trimmed IDs |
| Tests moved into the migration folders | `perf/*` → `migration/perf/`, `ModernPaymentOrderIT` → `migration/regression/`, the `--migrate` test from `ModernModeStartupTest` → `migration/MigrateWithModernModeTest`, `MigrationBoundaryTest` → `migration/`; `application-perf.properties` folded into the benchmark |
| `ModernApiRegressionIT` | Loads `golden/modern-seed-data.sql` instead of running `--migrate`; `ModernSeedFixtureIT` proves the file equals the `--migrate` output |
| `MigrationBoundaryTest` | Also checks tests and test resources outside the migration folders |
| New tests | `MigrationNotesCompletenessTest`, `Task5ConfigurationTest` |
| Proposal | ADR-19 split into its three columns; C10 (API text) renamed C15, as C10 already names the DDL defaults; test tree updated |
| `README.md` | Migration status, modern default, how to migrate and roll back |

## Removal check

On a local scratch branch, never pushed or merged: the four migration folders deleted (69 files, nothing else). The
suite passed (58 unit, 41 integration), legacy replay exact and modern regression ID1-only. It found two problems,
both fixed here: migration-only tests outside the folders, and `--migrate` exiting 0 with no migration code.

## Deviation from the plan

The plan had no work outside the docs, the mode and `@Deprecated`. The removal check showed the folder delete was not
clean, so the test moves, the seed fixture and the `--migrate` exit code were added in this story.

## Test result

`./mvnw clean verify`: 85 unit and 364 integration tests, 0 failures. Regenerate the evidence with the same command.
