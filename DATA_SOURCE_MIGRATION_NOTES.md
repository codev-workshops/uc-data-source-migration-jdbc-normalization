# Data Source Migration Notes: legacy CDW → normalized modern schema

This file covers moving the loan service from the all-VARCHAR legacy tables (`CDW_BORR_MSTR`, `CDW_LN_PROD`,
`CDW_LN_ACCT`, `CDW_PMT_HIST`) to the normalized tables (`borrowers`, `loan_products`, `loan_accounts`, `payments`)
defined in `src/main/resources/schema-modern.sql`. The column mappings come from `data/mappings/column_mappings.md`.

The REST API contract stays the same. The only exception is the approved change from 500 to 404 for unknown IDs
(see [RELEASE_NOTES.md](RELEASE_NOTES.md)).

## Approved decisions

| # | Decision | How it is implemented |
|---|----------|-----------------------|
| 1 | Unknown IDs return 404 instead of 500, with a consistent error body | `GlobalExceptionHandler` + `ApiError`; documented in `RELEASE_NOTES.md` |
| 2 | Load targets: p95 < 200 ms, p99 < 500 ms, ≥ 100 req/s, errors < 0.1% | Gatling assertions in `LoanApiReadMixSimulation` |
| 3 | Legacy entities, repositories and datasource stay deployed and readable after cutover | `LegacyDataSourceConfig`, `entity/Legacy*`, `repository/Legacy*` and `LegacyLoanDataProvider` are unchanged and marked `@Deprecated` (still used for rollback) |
| 4 | The app is read-only. No dual-write and no write-path changes | No write endpoints were added. The only POST endpoint is the admin migration endpoint, which is disabled by default and writes only to the modern schema. See [Post-migration writes](#post-migration-writes) |

## Architecture

```
LoanController / BorrowerController   (endpoint signatures and DTOs unchanged)
        │
   LoanService ── app.datasource.mode ──┬─ legacy    → LegacyLoanDataProvider  (original string parsing, CDW_* tables)
                                        ├─ modern    → ModernLoanDataProvider  (typed entities, no string parsing)
                                        └─ dual-read → serve legacy, shadow-read modern, DualReadComparator logs diffs
```

- Two persistence units: legacy (`spring.datasource.*`, primary) and modern (`app.datasource.modern.*`,
  `jdbc:h2:mem:moderndb`). Each one has its own `EntityManagerFactory` and transaction manager, and each scans its own packages.
- `LoanService` reads the mode on every call, so tests and operators can flip it without a restart.
- `ModernDtoMapper` formats typed values only at the API boundary (`LocalDate` → `MM/dd/yyyy`, enum → display
  string such as `"Single Family Residence"` or `"Non-Sufficient Funds"`).

## Datasource flag

| Property | Values | Default |
|----------|--------|---------|
| `app.datasource.mode` | `legacy`, `modern`, `dual-read` | `legacy` |
| `app.migration.run-on-startup` | run the migration once at startup | `false` |
| `app.migration.admin-endpoint-enabled` | expose `POST /api/admin/migrate`. Keep it `false`: the endpoint has no authentication; use the startup runner instead | `false` |
| `app.migration.fail-on-reconciliation-failure` | stop startup if reconciliation fails | `true` |
| `app.migration.spot-check-sample-size` | rows checked field by field per table (`0` = all) | `0` |
| `app.migration.ssn-hash-key` | HMAC-SHA256 key used to re-hash SSNs | dev placeholder. **Must be supplied from a secret store in any real environment** |

The `cutover` Spring profile (`application-cutover.properties`) sets `mode=modern`, `run-on-startup=true` and
`fail-on-reconciliation-failure=true`.

## Migration (Phase 3)

`MigrationService` reads every legacy row and transforms it with `LegacyToModernTransformer` and `LegacyValueParser`.
It then writes the modern rows in FK order (borrowers → products → accounts → payments).

- **Types:** `MM/DD/YYYY` → `DATE` (strict, so values like `02/30/2020` are rejected). Commas are stripped before
  parsing to `DECIMAL`, and the column precision and scale are enforced. Integers are range-checked.
- **Codes:** `ACT/INA` → `ACTIVE/INACTIVE`. `ACT/CLO/DFT/FRB` → `ACTIVE/CLOSED/DEFAULT/FORBEARANCE`.
  `REG/EXT/PRT/PRE` → `REGULAR/EXTRA/PARTIAL/PREPAYMENT`. `PST/REV/NSF/PND` → `POSTED/REVERSED/NSF/PENDING`.
  `SFR/CND/MFR/TWN` → `SINGLE_FAMILY/CONDOMINIUM/MULTI_FAMILY/TOWNHOUSE`. Product `ACT/INA` → `true/false`.
  Unknown codes are quarantined.
- **Keys:** `BORR_ID` → `borrowers.external_id`. `PROD_CD` → `loan_products.code`. `LN_ACCT_NBR` →
  `loan_accounts.account_number`. FKs are resolved to modern surrogate IDs. `PMT_SEQ_NBR` → `payments.external_ref`.
- **SSN:** re-hashed with HMAC-SHA256 (`hmacsha256:<64 hex>`). The raw value is never stored.
- **Null/blank:** blank optional fields become `NULL`. A blank required field quarantines the row.
- **Quarantine:** a malformed row is never dropped silently. One row per problem is written to `migration_errors`
  (run id, table, key, field, raw value, message), and the row is skipped. Dependent rows, such as a payment of a
  quarantined loan, are quarantined too.
- **Duplicates:** keys are trimmed. A second row with the same key is quarantined, and unique constraints act as a
  backstop. A dependent row whose FK points at a duplicated key resolves only when its raw value
  equals the surviving row's raw key; any other spelling is quarantined instead of being guessed. Rows that already exist in the modern schema are skipped (`alreadyPresent`), so re-runs are idempotent.
- **Concurrency:** only one run can execute at a time. A concurrent `POST /api/admin/migrate` gets 409.
- **Audit (Phase 5):** every migrated account and payment gets a `MIGRATED` row in
  `loan_account_status_history` / `payment_status_history`. Status changes must go through
  `LoanAccount.changeStatus(...)` / `Payment.changeStatus(...)`, which append a `STATUS_CHANGE` row. Calling the plain
  setter on a persisted entity throws an exception.

### Reconciliation result (seed data)

Each run writes its results to `migration_report` and to the log (`RECON <runId> ...`). Result from the cutover startup:

| Check | Result |
|-------|--------|
| Row counts | borrowers 5/5, loan_products 5/5, loan_accounts 5/5, payments 10/10 |
| Amount sums (legacy = modern) | original_amount 1,590,000.00 · current_balance 1,403,234.79 · monthly_payment 8,768.21 · escrow_balance 18,876.37 · appraised_value 2,147,000.00 · payments total 17,536.42 / principal 7,508.52 / interest 9,584.56 / escrow 1,243.34 / late_fee 47.50 · annual_income 505,500.00 · product min/max 200,000.00 / 4,922,030.00 |
| FK orphans | 0 in all 5 FK relationships (accounts→borrowers, accounts→products, payments→accounts, both history tables) |
| Audit coverage | 0 accounts and 0 payments without a `MIGRATED` event |
| Field-level spot check | all fields match for 5 borrowers, 5 products, 5 accounts, 10 payments |
| Overall | **PASS, fullMatch = true, 0 quarantined rows** |

`MigrationDataQualityIntegrationTest` covers the failure side. It injects malformed, duplicate and orphan rows and checks
that each one is quarantined with its raw value. It also tampers with modern data and checks that the row-count,
amount-sum, spot-check and audit-coverage checks fail.

## Tests (Phase 6)

Run with `mvn verify`. This runs the tests, writes the JaCoCo report to `target/site/jacoco/index.html` and applies the
`jacoco:check` gate. `mvn test jacoco:report` also works. CI (`.github/workflows/ci.yml`) runs `mvn verify` and uploads `jacoco-report` and `surefire-reports` as artifacts.

| Suite | What it covers |
|-------|----------------|
| `LegacyValueParserTest`, `SsnHasherTest`, `LegacyToModernTransformerTest` | every mapping rule, leap years, malformed dates and amounts, scale and precision, null/blank values, unknown codes, error aggregation |
| `MigrationServiceTest`, `MigrationStartupAndAdminTest` | duplicate, blank-key and missing-FK quarantine, idempotent skip, `MIGRATED` events, concurrent-run rejection, fail-fast startup, 422 on reconciliation failure |
| `MigrationIntegrationTest`, `MigrationDataQualityIntegrationTest` | full migration of the seed data, quarantine of dirty data, detection of tampered data |
| `LegacyLoanDataProviderTest`, `ModernLoanDataProviderTest`, `ModernDtoMapperTest` | both providers and every display string |
| `LoanServiceTest`, `DualReadComparatorTest`, `GlobalExceptionHandlerTest` | flag routing, 404 exceptions, dual-read diffs and failure isolation, error bodies |
| `LegacyModeApiTest`, `ModernModeApiTest`, `DualReadModeApiTest` (MockMvc) | the same contract suite in each mode: golden-file comparison of all 17 responses, field-level assertions, unknown IDs → 404, malformed path variables, unknown payment history → `200 []`, unknown route → 404, POST/PUT/DELETE → 405, OpenAPI docs, 0 dual-read mismatches |
| `EmptyDataApiTest`, `AdminMigrationEndpointTest` | empty result sets, admin endpoint disabled by default and working when enabled |
| `CutoverRollbackTest` | the `cutover` profile serves modern data after a passing reconciliation. Flipping the flag to legacy serves the exact legacy golden files, and the legacy tables are intact |

Results: **all tests pass (2 skipped: golden capture, which runs only with `-Dgolden.capture=true`)**.

JaCoCo line coverage, gated at ≥ 85% for these packages:

| Package | Line coverage |
|---------|---------------|
| `service` | 100% |
| `service.provider` | 100% |
| `migration` | 99.3% |

Golden comparison: legacy mode must match exactly, including `BigDecimal` scale. Modern mode compares numbers by value,
because `DECIMAL(12,2)` columns serialize as `285000.00` where legacy returned `285000`. All strings, dates, order and
structure must be identical.

## Load test

Gatling 3.10 Java DSL: `src/gatling/java/com/workshop/loanservice/load/LoanApiReadMixSimulation.java`. The traffic mix
is 40% list loans, 25% loan detail, 20% borrower detail and 15% payment history, with IDs chosen at random. The load
ramps from 1 to 150 users/s over 15 s and then holds 150 users/s for 120 s (open model, one request per user).

```bash
java -jar target/loan-service-1.0.0.jar --server.port=8080                                # legacy
java -jar target/loan-service-1.0.0.jar --server.port=8081 --spring.profiles.active=cutover  # modern
mvn -Pload-test gatling:test -Dload.baseUrl=http://localhost:8080 -Dload.label=legacy
mvn -Pload-test gatling:test -Dload.baseUrl=http://localhost:8081 -Dload.label=modern
# optional: -Dload.rps=150 -Dload.durationSeconds=120 -Dload.rampSeconds=15
```

Each run fails the build if a target is missed. The HTML report is written to `target/gatling/<run>/index.html`.

Results (8-vCPU dev VM, H2 in-memory, both apps on the same host, 19,132 requests per run):

| Datasource | p95 | p99 | max | Throughput* | Errors | Targets |
|------------|-----|-----|-----|-------------|--------|---------|
| legacy | 2 ms | 6 ms | 85 ms | 141.7 req/s | 0% | all met |
| modern | 3 ms | 8 ms | 31 ms | 141.7 req/s | 0% | all met |

| Request (p95 / p99 ms) | legacy | modern |
|------------------------|--------|--------|
| list loans (40%) | 2 / 6 | 3 / 7 |
| loan detail (25%) | 2 / 5 | 3 / 7 |
| borrower detail (20%) | 3 / 7 | 4 / 9 |
| payment history (15%) | 3 / 6 | 3 / 8 |

\* The mean includes the 15 s ramp. The steady state is 150 req/s.

On this data set the modern path is about 1–2 ms slower at p95/p99. The likely reason is the JPA join-fetch queries
(the legacy path reads flat rows), but this was not profiled. Both paths stay far below the targets. These numbers come
from a 5-row in-memory data set. Before production cutover, repeat the run against a production-sized persistent
database.

## Cutover (Phase 7)

1. Deploy with `app.datasource.mode=dual-read` (on a persistent DB, after running the migration). Review the
   `DUAL-READ DIFF` / `DUAL-READ ERROR` log lines. The target is 0 diffs; differences that are only numeric scale are
   not counted.
2. Run the migration (`app.migration.run-on-startup=true`, as in the `cutover` profile; the unauthenticated admin endpoint stays disabled). Confirm
   that the latest `migration_report` row for the run is `OVERALL PASS`.
3. Set `app.datasource.mode=modern` (or use the `cutover` profile).
4. Validate with the checklist below.

### Rollback

Set `app.datasource.mode=legacy` and restart, or change the bound property at runtime. No data movement is needed,
because the legacy datasource, entities and repositories remain deployed, read-only and untouched. `CutoverRollbackTest`
verifies this: after the flag flip, all 17 golden responses match exactly.

### Validation checklist

- [ ] `migration_report`: `OVERALL` passed, `fullMatch=true`. Any `quarantinedRows` are reviewed in `migration_errors`
- [ ] Row counts, amount sums and 0 FK orphans (queries are logged with each `FK_ORPHANS` check)
- [ ] Golden-file diff: `mvn test -Dtest='*ModeApiTest,CutoverRollbackTest'`
- [ ] Smoke test: `GET /api/loans`, `/api/loans/LN-2019-00142`, `/api/loans/LN-2019-00142/payments`,
      `/api/borrowers`, `/api/borrowers/B-10001` return 200. `/api/loans/NOPE` returns 404 with the error body
- [ ] Dual-read log review: 0 `DUAL-READ DIFF` lines
- [ ] `/v3/api-docs` and `/swagger-ui/index.html` are reachable
- [ ] Rollback rehearsal: flip to `legacy`, re-run the smoke test, flip back

### Post-migration writes

The application is **read-only**. No dual-write, change-data-capture or other sync mechanism has been built, and none
will be built without separate approval. Legacy data changes made after the migration are **not** propagated to modern.
If write endpoints are ever added, a sync design (dual-write or CDC, conflict rules, reconciliation cadence) must be
approved before implementation.

## Risks and limitations

- **Schema script:** `schema-modern.sql` uses `IF NOT EXISTS`, so a restart against an already-initialized modern
  database does not fail. Column changes still need a migration tool.
- **H2 in-memory:** both databases are recreated on every start, so modern mode needs the migration at startup (the
  `cutover` profile does this). A production migration needs persistent legacy and modern databases, a managed schema
  (Flyway/Liquibase instead of `spring.sql.init`), a one-off migration job with its report archived, and a secret
  `ssn-hash-key`.
- **Malformed legacy data:** it is quarantined and reported, never dropped. Reconciliation then passes with
  `fullMatch=false`, and the quarantined rows must be fixed at the source and re-migrated (re-runs are idempotent).
- **Status expansion mismatches:** these are caught by the golden files in modern mode and by dual-read diffs.
- **Payment ordering:** legacy sorted `PMT_DT` as a string, while modern sorts by a real date. The results are
  identical for the current data, but they would differ for histories that span years with lexically out-of-order dates.
- **Numeric scale:** modern returns fixed column scale (`285000.00`). The values are equal, and this is documented for
  consumers in `RELEASE_NOTES.md`.
