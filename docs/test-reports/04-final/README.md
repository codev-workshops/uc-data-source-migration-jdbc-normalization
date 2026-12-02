# S4 final regression summary (Task 4)

Every mode replays the 20 golden cases recorded in S0 (`docs/test-reports/00-baseline/`, the "before") on the final code
and compares status, headers, content type and body. Payloads and diffs are not committed; regenerate them with
`./mvnw clean verify -Dcomparison.label=04-final` (reports under `target/api-comparison/04-final*/`).

- **Run 1:** full `./mvnw clean verify`: 72 unit and 144 integration tests, 0 failures.
- **Run 2:** the regression and stage tests again (`-Dcomparison.label=04-final-rerun`): 120 tests, 0 failures, same results as run 1.
- **Discrepancy gate (R3):** 0 `MIGRATION_DISCREPANCY` errors in every stage. The only ERROR lines in the build come from
  `DiscrepancyLoggingTest`, which plants differences on purpose.

## Results per case

`IDENTICAL` means byte-for-byte equal in `legacy` and the legacy-returning routes (exact comparison), and equal except
approved ID1/ID2 differences in the modern-returning routes and `mode=modern` (approved comparison).

| Case | Request | Status | legacy | migration LEGACY_ONLY | migration BOTH_RETURN_LEGACY | migration BOTH_RETURN_MODERN | migration MODERN_ONLY | modern |
|---|---|---|---|---|---|---|---|---|
| loans-list | `GET /api/loans` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-LN-2019-00142 | `GET /api/loans/LN-2019-00142` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-LN-2020-00398 | `GET /api/loans/LN-2020-00398` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-LN-2018-00089 | `GET /api/loans/LN-2018-00089` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-LN-2021-00567 | `GET /api/loans/LN-2021-00567` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-LN-2017-00034 | `GET /api/loans/LN-2017-00034` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| loan-unknown | `GET /api/loans/LN-DOES-NOT-EXIST` | 500 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrowers-list | `GET /api/borrowers` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-B-10001 | `GET /api/borrowers/B-10001` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-B-10002 | `GET /api/borrowers/B-10002` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-B-10003 | `GET /api/borrowers/B-10003` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-B-10004 | `GET /api/borrowers/B-10004` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-B-10005 | `GET /api/borrowers/B-10005` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| borrower-unknown | `GET /api/borrowers/B-DOES-NOT-EXIST` | 500 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-LN-2019-00142 | `GET /api/loans/LN-2019-00142/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-LN-2020-00398 | `GET /api/loans/LN-2020-00398/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-LN-2018-00089 | `GET /api/loans/LN-2018-00089/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-LN-2021-00567 | `GET /api/loans/LN-2021-00567/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-LN-2017-00034 | `GET /api/loans/LN-2017-00034/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |
| payments-unknown-loan | `GET /api/loans/LN-DOES-NOT-EXIST/payments` | 200 | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL | IDENTICAL |


## Approved differences per mode

| Mode | Strictness | ID1 | ID2 | Other differences |
|---|---|---|---|---|
| legacy | exact | 0 | 0 | 0 |
| migration LEGACY_ONLY | exact | 0 | 0 | 0 |
| migration BOTH_RETURN_LEGACY | exact | 0 | 0 | 0 |
| migration BOTH_RETURN_MODERN | approved | 15 | 0 | 0 |
| migration MODERN_ONLY | approved | 15 | 0 | 0 |
| modern | approved | 15 | 0 | 0 |

ID1 (decimal scale): all 15 are `originalAmount` gaining `.00` (5 loans list, 5 loan details, 5 inside borrower details).
ID2 (payment order by real date) applies to none of the seed loans, because no loan has payments across a year boundary.
`allowed-differences.json` holds only ID1 and ID2, each with a reason and a proposal entry (`AllowedDifferencesTest`).

## Endpoint coverage

`EndpointCoverageTest` reads the controllers and checks every endpoint has golden cases, and each `{id}` endpoint has a
known and an unknown id:

| Endpoint | Cases |
|---|---|
| `GET /api/loans` | 1 |
| `GET /api/loans/{id}` | 5 known, 1 unknown (HTTP 500) |
| `GET /api/loans/{loanId}/payments` | 5 known, 1 unknown (HTTP 200, `[]`) |
| `GET /api/borrowers` | 1 |
| `GET /api/borrowers/{id}` | 5 known, 1 unknown (HTTP 500) |
