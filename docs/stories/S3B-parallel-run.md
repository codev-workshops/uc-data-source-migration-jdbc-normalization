# S3B: parallel run, runtime switch, admin page

**Branch:** `feature/rakhitha/s3b-parallel-run` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Design:** proposal section 4.8, R3 · **Evidence:** `docs/test-reports/03b-stage1/` to `03b-stage4/`

*As an* operator, *I want* `mode=migration` to run legacy and modern side by side, compare every response and let me switch the route at runtime from a local admin page, *so that* the cut-over can move forward stage by stage and back to legacy at any moment without a restart.

## What changed

| Item | Change |
|---|---|
| `config.LoanServiceMode` | Adds `MIGRATION` |
| `config.LoanServiceSelectionConfig` | `mode=migration` uses the `migrationLoanOperations` bean; no import of the `migration` package (fails startup if the package is missing) |
| `migration.parallelrun.MigrationRoute` | `LEGACY_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`, `MODERN_ONLY`: each says which sides run and which one is returned |
| `migration.parallelrun.MigrationRouteHolder` | The live route in an `AtomicReference`; starts from `app.loan-service.migration.route`, not persisted |
| `migration.parallelrun.MigrationLoanService` | Reads the route once per call, runs the returned side first, returns its result or exception unchanged, never lets the other side's error reach the caller, times each side, compares both at DTO level |
| `migration.parallelrun.ParallelRunComparator` | The golden harness's categories (value, type, missing/extra field, order, numeric scale) plus `OUTCOME_CHANGED` (result vs exception, or a different exception). Approves only `migration/allowed-differences.json`, a copy of the golden ID1/ID2 rules (a test keeps them identical) |
| `MIGRATION_DISCREPANCY` logger | ERROR per unapproved difference (`op`, `key`, `route`, `path`, both values, `category`), at most 20 lines per call plus a total; emails and phone numbers masked; approved ID1/ID2 at INFO |
| `migration.parallelrun.ParallelRunMetrics` | Per route, operation and side: calls, errors, min/avg/p95/max ms; per route and operation: matches, mismatches, approved differences. Logged on reset and at shutdown |
| `migration.admin` | Only with `mode=migration` and `app.loan-service.runtime-switch.enabled=true`: a second connector on `app.admin.address:app.admin.port` (127.0.0.1:8081); `/admin/**` only there, `/api/**` never there (404); every POST needs `Origin` `http://127.0.0.1:8081` or `http://localhost:8081` and the startup token (403, audited); route, metrics, metrics reset, integrity run and result, last 50 audit lines, `admin.html` |
| `migration.admin.IntegrityCheckRunner` | Reruns the migration's own checks (KL9, D4, I1 to I11, DQ1) from `MigrationReconciliation` in a read-only transaction that is always rolled back; 30 s query timeout; one run at a time (409); I8 compares `LEGACY` with its state at server start |
| `migration/migration.properties` | `app.loan-service.migration.route=LEGACY_ONLY`, `...discrepancy-check.enabled=true`, `app.loan-service.runtime-switch.enabled=false`, `app.admin.address=127.0.0.1`, `app.admin.port=8081` |
| Audit | Route changes, metrics resets, integrity runs and rejected attempts go to `MIGRATION_AUDIT` (`logs/migration-audit.log`, non-rotating) |

## Tests

| Test | Proves |
|---|---|
| `DiscrepancyLoggingTest` | Each route calls and returns the right side; value and outcome differences are ERRORs with the contract fields; the other side's error never reaches the caller; masking and the 20-line cap; ID2 only when modern is newest first; check off = timings only; a route change during a call does not mix routes; live rules equal the golden rules |
| `ParallelRunMetricsTest` | Timings and errors are kept per side |
| `Stage1LegacyOnlyIT` to `Stage4ModernOnlyIT` (`DiscrepancyGateIT`) | The 20 golden cases through `mode=migration` on each route, on one running server: `exact` when legacy is returned, `approved` (ID1/ID2 only) when modern is returned, zero `MIGRATION_DISCREPANCY` ERRORs |
| `MigrationRouteRuntimeIT` | A switch takes effect on the next request with no restart; back to `LEGACY_ONLY` gives the same bytes; metrics per route/side, reset; `MODERN_ONLY` does no comparison |
| `AdminAccessIT` | Admin only on the admin port, API never there; POST without/with wrong Origin or token is 403 and audited; no admin beans without the runtime switch |
| `IntegrityCheckIT` | All checks pass on the migrated seed and nothing is written; a changed amount fails I2 and I6 |

Stage 5 (`mode=modern` after a restart) is `ModernApiRegressionIT`; back to `mode=legacy` is `ApiRegressionIT`.

## Acceptance

| Criterion | Result |
|---|---|
| All 4 route stages pass | 4 × 20/20; legacy-returning stages `IDENTICAL` exact, modern-returning stages 15 × ID1, 0 × ID2 |
| Zero `MIGRATION_DISCREPANCY` | 0 ERRORs in every stage |
| Switch back to legacy is the exact baseline | `MigrationRouteRuntimeIT`, `Stage1LegacyOnlyIT`, `ApiRegressionIT` |
| Admin access controls | `AdminAccessIT` |
| Integrity checks pass | `IntegrityCheckIT` |

## Deviations

- Metrics are logged on reset and at shutdown, not on a timer.
- The admin page's I8 compares `LEGACY` with its state when the server started (the migration run's backup is in another process).
- The stage runs use the 20 golden requests, not production-like traffic; that is R3 in production (cut-over plan phase 4).
