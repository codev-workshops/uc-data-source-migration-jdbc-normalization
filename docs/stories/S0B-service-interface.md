# S0B: service interface and legacy move (prep for Task 3)

**Branch:** `feature/rakhitha/s0b-service-interface` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Evidence:** `docs/test-reports/00b-service-interface/`

*As a* developer, *I want* the controllers to depend on an interface and the original code moved, unchanged, into `legacy.*`, *so that* the typed service (S3) and the parallel run (S3B) can be plugged in while `mode=legacy` still runs the original code.

## What changed

| Item | Change |
|---|---|
| `entity/Legacy*`, `repository/Legacy*`, `service/LoanService` | `git mv` to `legacy.entity`, `legacy.repository`, `legacy.service`; only `package` and `import` lines changed |
| `service.LoanOperations` | New interface with the 5 public `LoanService` methods and identical signatures |
| `legacy.service.LegacyLoanServiceAdapter` | New; forwards each call to the original `LoanService`; no logic |
| `config.LoanServiceSelectionConfig`, `LoanServiceProperties`, `LoanServiceMode` | New; `app.loan-service.mode` picks the `@Primary LoanOperations` bean once at startup and logs it. Only `legacy` exists; any other value fails startup |
| `LoanController`, `BorrowerController` | Field and constructor type `LoanService` → `LoanOperations`; field name and logic unchanged |
| `application.properties` | `app.loan-service.mode=legacy` |

## Tests

| Test | Proves |
|---|---|
| `LegacyCodeIntegrityTest` | The 11 frozen files still equal `main` after the move; the adapter is now frozen too (`legacy-integrity-s0b.sha256`) |
| `LegacyBoundaryTest` | Only `legacy`, `config` and `migration` reference `com.workshop.loanservice.legacy`; includes a planted-violation check |
| `LegacyAdapterDelegationTest` | Each call is passed once with the same arguments; the same result object and exception come back |
| `LegacyPathWiringTest` | One `LoanOperations` (the adapter) holding the one `LoanService`; both controllers hold the adapter; `mode=bogus` fails startup |
| `ApiRegressionIT` | 20/20 `IDENTICAL` against the S0 baseline in `exact` mode, twice |

## Acceptance

| Criterion | Result |
|---|---|
| Regression `exact` | 20/20 `IDENTICAL`, two runs |
| Renames show only `package`/`import` changes | 9 renames, 0 other changed lines (`git diff -M`) |
| Unknown mode fails startup | `LegacyPathWiringTest.unknownModeFailsStartup` |
| Adapter frozen | Negative check: editing one comment line in the adapter failed `LegacyCodeIntegrityTest` |
