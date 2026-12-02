# S0: API baseline capture (prep for Task 4)

**Branch:** `feature/rakhitha/s0-api-baseline` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Evidence:** `docs/test-reports/00-baseline/`

*As a* developer, *I want* every current API response recorded, *so that* I can prove later that the migration didn't change any of them.

## What was built (test code only)

| Item | Purpose |
|---|---|
| `regression.ApiCaseCatalog` | The 20 cases: list, 5 details and one unknown ID for loans and borrowers; payments for 5 loans and one unknown loan |
| `regression.ApiRegressionIT` | Real HTTP on a random port. `-Dgolden.mode=record` writes golden files (refuses to overwrite); the default replays and compares |
| `regression.JsonPayloadComparator` | Status, stable headers, JSON tree with `BigDecimal` numbers, then raw bytes; categories from proposal section 7.3 plus `STATUS_CHANGED`, `HEADER_CHANGED`, `RAW_FORMAT_CHANGED` |
| `regression.ComparisonReportWriter` | `target/api-comparison/<label>/` with `summary.md`, `actual/`, `diff/` |
| `regression.LegacyDataBaselineIT` | Legacy row counts, amount totals and row hashes must equal the S0 manifest |
| `integrity.LegacyCodeIntegrityTest` | The 11 frozen legacy files must match `main` (ignoring `package`, `import`, `@Deprecated`) |
| `support.IsolatedDatabaseTest` + `application-test.properties` | One in-memory database per test context |
| `pom.xml` | `maven-failsafe-plugin` added so `./mvnw verify` runs the `*IT` classes |

## Decisions

- **JDK `HttpClient` instead of `TestRestTemplate`:** gives the raw bytes and exact control of the request headers (`Accept: application/json`), so the golden body is exactly what a client receives.
- **Raw-byte check after the JSON check:** catches field-order and formatting changes the JSON tree hides; field order is part of the contract.
- **Volatile data masked:** `$.timestamp` in error bodies; `Date`, `Keep-Alive` and `Connection` headers are not recorded.
- **Only `exact` strictness in S0:** `approved` mode with `allowed-differences.json` arrives in S3.

## Commands

```bash
./mvnw verify                                   # compare (default); report in target/api-comparison/local/
./mvnw verify -Dcomparison.label=<NN-story>     # labelled report for a story
./mvnw verify -Dgolden.mode=record              # S0 only; fails if golden files exist
```

## Acceptance

| Criterion | Result |
|---|---|
| No production code changes | `src/main` unchanged; every golden meta records `productionCodeUnchanged: true` |
| 20 cases incl. two 500 and one `[]` | Recorded |
| Compare right after recording passes in `exact` mode | 20/20 `IDENTICAL` |
| Two runs give identical results | Second run identical (timestamps masked) |
| Harness detects a change | Negative check: changing one golden amount by 0.01 failed exactly that case (`VALUE_CHANGED`) |
