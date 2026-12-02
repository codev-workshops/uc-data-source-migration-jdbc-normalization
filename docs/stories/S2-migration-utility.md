# S2: `--migrate` migration utility (Task 2)

Branch `feature/rakhitha/s2-migration`. Depends on S1. All code is under `com.workshop.loanservice.migration.utility`,
its settings in `src/main/resources/migration/`; nothing outside `migration` references it (`MigrationBoundaryTest`).

## What was built
- `java -jar target/loan-service-1.0.0.jar --migrate`: separate non-web process, exit code 0 only when every check passes.
  `--app.backup.restore-from=<backup dir>` with `--migrate` restores MODERN from a verified backup (L2).
- Order: schema-version check (Flyway V1), verified backup of LEGACY and MODERN (`SCRIPT` files, SHA-256 manifest,
  legacy snapshot, modern counts), read LEGACY, write MODERN in one transaction, KL9 stops and I1-I8, I10, I11, DQ1
  before commit, change log written before commit, commit, identity restart, I9, report.
- Strict parsing (`LegacyValueParser`): strict `MM/dd/yyyy`, commas removed, precision and scale enforced, no defaults.
- Closed code lists (`LegacyCodeMapper`); unknown codes are rejected.
- Payment IDs (`PaymentIdAssigner`): `payment_id` keeps `PMT_SEQ_NBR`; `id` derived from `PMT-<digits>`, otherwise
  generated above every ID in use with `NOT_NUMERIC`, `OUT_OF_RANGE` or `ID_TAKEN`.
- Rejections: reasons per column, `CHILD_OF_REJECTED`, duplicates; approved non-operational rejections are loaded
  from `app.migration.approved-rejections` (CSV `table,legacy_key,category,approver`). Operational ones always fail I7.
- Data quality (DQ-P1..P3, DQ-L1, DQ-B1) logged as `DATA_QUALITY` and compared LEGACY vs MODERN (DQ1); nothing corrected.
- Reports per run in `migration-reports/<run>/`: `migration-report.json`, `migration-changes.csv`, `migration.log`,
  `backup-manifest.json`. Audit trail: append-only, non-rotating `logs/migration-audit.log`.
- Re-runs skip migrated rows (`ALREADY_MIGRATED_SKIPPED`) and insert nothing.

## Tests
`LegacyValueParserTest`, `LegacyCodeMapperTest`, `PaymentIdAssignerTest`, `MigrationBoundaryTest`,
`SeedMigrationIT` (every field vs the independently derived `expected-modern-rows.json`, re-run, identity restart,
backup and restore, `--migrate` exit code), `CleanMigrationGateIT` (R4 gate), `MigrationEdgeCaseIT` (planted rows:
invalid values, orphans, children of rejected rows, padded duplicate, trims and blanks, generated IDs, year boundary,
KL9 stops, approved vs operational rejections, tampered data, failing backup and report folder),
`LegacyModeWithoutMigrationTest`, plus every earlier test and the 20 golden replays.

## Evidence
`docs/test-reports/02-migration/`: seed run 5/5/5/10, zero rejections, all IDs derived, next payment ID
`2025120006`, 11 `DATA_QUALITY` lines equal to the baseline; second run inserted nothing.
