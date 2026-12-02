# S3: typed modern service (Task 3)

**Branch:** `feature/rakhitha/s3-modern-service` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Evidence:** `docs/test-reports/03-after-s3/`

*As a* developer, *I want* a `LoanService` that reads the typed `MODERN` schema with no string parsing, *so that* `mode=modern` serves the same API as legacy apart from the approved differences ID1 and ID2.

## What changed

| Item | Change |
|---|---|
| `service.LoanService` | New `LoanOperations` implementation on the modern repositories. Dates formatted `MM/dd/yyyy`, enums turned into the legacy labels, `Unknown` only for a null value, a missing amount returned as `0` as before. No parsing, no legacy imports |
| `config.LoanServiceMode` | Adds `MODERN` (Hibernate `validate` applies to it) |
| `config.LoanServiceProperties` | `app.loan-service.fail-on-empty-modern` (default `true`) |
| `config.LoanServiceSelectionConfig` | `mode=modern` builds the typed service; startup fails while `MODERN` has no borrowers, telling the operator to run `--migrate` or use `mode=legacy` |
| `repository.*` | `findAllByOrderByIdAsc` (borrowers, loans) and `findByBorrowerExternalIdOrderByIdAsc`: lists in `id` order |
| `migration.utility` (S2 code) | Legacy rows are read `ORDER BY _ROWID_` and processed in legacy row order (padding duplicates still grouped, exact key first), so `id` order equals the order the legacy API lists them in. Before, rows were processed in key order and `GET /api/loans` came back in a different order |
| `original legacy.service.LoanService` | Unchanged |

## Tests

| Test | Proves |
|---|---|
| `ModernLoanServiceLabelTest` | Every enum value gets its legacy label, null gives `Unknown`, `MM/dd/yyyy`, amount scale kept |
| `ModernServiceBoundaryTest` | The modern service has no parsing or legacy references (with `LegacyBoundaryTest`) |
| `ModernModeStartupTest` | `mode=modern` on an empty `MODERN` schema fails startup with the `--migrate` hint; `--migrate` itself still runs with `mode=modern` (the migration process turns the guard off) |
| `ModernPaymentOrderIT` | A January 2026 payment: legacy lists it last (text sort), modern first (real date, ID2) |
| `AllowedDifferences(Test)` | `golden/allowed-differences.json` holds only ID1 and ID2; ID1 only for `originalAmount` scale, ID2 only for payment lists that are sorted newest first; the raw-body check still catches any other change |
| `ApiRegressionIT` | `mode=legacy`, `exact`: 20/20 `IDENTICAL` |
| `ModernApiRegressionIT` | Runs `--migrate`, then the 20 cases in `mode=modern`, `approved`: 20/20 after removing 15 ID1 differences |
| `LegacyCodeIntegrityTest` | Now picks the frozen file under `legacy/` when a modern file has the same name |

## Acceptance

| Criterion | Result |
|---|---|
| `mode=modern` regression differs only by ID1/ID2 | 20/20, two runs; 15 ID1, 0 ID2 |
| Original `LoanService` unchanged | `LegacyCodeIntegrityTest` |
| No parsing in the service | `ModernServiceBoundaryTest`, `LegacyBoundaryTest` |
| Legacy unaffected | `mode=legacy` 20/20 `IDENTICAL` `exact`, two runs |
| Full `./mvnw verify` | 118 tests, 0 failures (117 in the recorded evidence, plus the review fix test) |

## Notes

- The S2 seed-run evidence in `docs/test-reports/02-migration/` was recorded before the processing-order change; counts, checks and payment IDs are unaffected, only the surrogate `id` values of loans follow legacy row order now.
- `JsonPayloadComparator` keeps the exact decimal text (`withExactBigDecimals`), so reports show `285000.00`, not `2.85E+5`.
