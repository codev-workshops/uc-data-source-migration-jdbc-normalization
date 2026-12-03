# S5 final report (Task 5)

Final state of this exercise: `app.loan-service.mode=modern` is the default, every `legacy.*` class is `@Deprecated`,
and nothing is cleaned up. Payloads and diffs are not committed; `./mvnw clean verify` regenerates them under
`target/api-comparison/`.

## Full suite on the S5 branch

- `./mvnw clean verify`: 85 unit and 364 integration tests, 0 failures.
- **Legacy replay after `@Deprecated`:** `ApiRegressionIT` (`mode=legacy`, exact): 20/20 identical to the S0 baseline.
  `LegacyCodeIntegrityTest` still matches `main` (it ignores `package`, `import` and `@Deprecated` lines).
- **Modern regression:** `ModernApiRegressionIT` (`mode=modern`, approved): 20/20, only the 15 ID1 scale changes.
- `MigrationNotesCompletenessTest`: every ID (ADR-01 to ADR-20, TD1, AS1, DV1–DV5, ID1–ID2, KL3–KL9, R1–R4, DQ1, C1–C16)
  is in `docs/DATA_SOURCE_MIGRATION_NOTES.md`, and each ADR has a decision, alternatives and reasoning.
- `Task5ConfigurationTest`: `application.properties` sets `mode=modern`; all 12 `legacy.*` classes are `@Deprecated`.

## Removal check (scratch branch, not merged)

Local branch `scratch/s5-removal-check`, never pushed. It deletes only the four migration folders:
`src/main/java/.../migration`, `src/main/resources/migration`, `src/test/java/.../migration`,
`src/test/resources/migration` (69 files). No other file is changed.

| Check | Result |
|---|---|
| Compiles | Yes |
| `./mvnw clean verify` | 58 unit and 41 integration tests, 0 failures |
| Legacy golden replay (`mode=legacy`, exact) | 20/20 identical |
| Modern golden regression (`mode=modern`, approved) | 20/20, only ID1 |
| Jar, `mode=legacy` | Serves; `GET /api/loans` is byte-identical to the golden body; port 8081 closed |
| Jar, `mode=modern` on an empty database | Refuses to start: "MODERN schema has no data. Run --migrate ..." |
| Jar, `mode=migration` | Refuses to start: "app.loan-service.mode=migration requires the migration package" |
| Jar, `--migrate` | Exit 1: "this build has no migration utility; nothing was migrated" |

### Found by the removal check and fixed in S5

1. **Migration-only tests outside the migration folders.** `ModernApiRegressionIT`, `ModernPaymentOrderIT`, the S4B
   `perf` tests and one test in `ModernModeStartupTest` used the migration utility, so deleting the folders broke the
   build. The perf tests, `ModernPaymentOrderIT` and that test now live under `src/test/java/.../migration/` (perf
   resources under `src/test/resources/migration/perf/`). `ModernApiRegressionIT` now loads
   `golden/modern-seed-data.sql`, and `ModernSeedFixtureIT` (migration folder) fails if that file differs from what
   `--migrate` produces from the seed. `MigrationBoundaryTest` (moved into the migration folder) now also checks the tests
   and test resources, so this can't come back.
2. **`--migrate` reported success with no migration code.** Without the package, `--migrate` started, did nothing and
   exited 0. `LoanServiceApplication.runMigration` now exits 1 with an error when there is no migration utility.

## Production removal (not done here)

The removal itself is cut-over plan phase 6 (`docs/architecture/06_PRODUCTION_CUTOVER_PLAN.md`), after R1–R4 and the
blockers KL8 and KL9 are closed. This check shows it is a folder delete; the code it leaves behind that only made sense
during the migration (the `migration` value of `LoanServiceMode`, the `--migrate` branch of `LoanServiceApplication`,
the optional `migration.properties` import, and later the `legacy` package and `LEGACY` schema) is listed for removal in
the notes, section 17.
