# Phase 0 — Legacy Baseline (pre-migration behavior)

Captured from the application running on the **legacy** datasource (`CDW_*` tables) before any
migration code was introduced. Golden files live in `src/test/resources/golden/` and are produced by
`GoldenFileCaptureTest`:

```bash
mvn test -Dtest=GoldenFileCaptureTest -Dgolden.capture=true
```

## Golden files

| Endpoint | Golden file(s) |
|----------|----------------|
| `GET /api/loans` | `loans.json` |
| `GET /api/loans/{id}` | `loan-<LN_ACCT_NBR>.json` (5 files) |
| `GET /api/loans/{loanId}/payments` | `payments-<LN_ACCT_NBR>.json` (5 files) |
| `GET /api/borrowers` | `borrowers.json` |
| `GET /api/borrowers/{id}` | `borrower-<BORR_ID>.json` (5 files) |
| Not-found behavior | `baseline-not-found-legacy.json` |

Files are pretty-printed with exact `BigDecimal` scale preserved (e.g. `"interestRate" : 4.750`).

## Observed behavior / quirks

| # | Behavior | Notes |
|---|----------|-------|
| 1 | **Unknown loan/borrower ID returns HTTP 500** (`RuntimeException` → Spring default error body `{timestamp,status:500,error:"Internal Server Error",path}`) | Approved to change to **404** with a consistent error body (see `RELEASE_NOTES.md`). |
| 2 | Unknown loan on `/api/loans/{loanId}/payments` returns **200 `[]`** | Kept unchanged (empty result set, not an error). |
| 3 | Amounts keep the scale of the legacy string: `"285,000"` → `285000`, `"0.00"` → `0.00`, `"4.750"` → `4.750` | Modern `DECIMAL(12,2)` returns `285000.00`; numerically equal (see migration notes). |
| 4 | Status/type codes are expanded to display strings: `ACT`→`Active`, `SFR`→`Single Family Residence`, `REG`→`Regular`, `PST`→`Posted`, `NSF`→`Non-Sufficient Funds`; unknown codes are passed through raw, `null` → `Unknown` | Modern path must return identical strings. |
| 5 | Blank/null amounts are returned as `0`; blank credit score → `null` | |
| 6 | Dates are returned as the raw `MM/DD/YYYY` string | Modern path formats `LocalDate` back to `MM/dd/yyyy`. |
| 7 | Payments are ordered by `PMT_DT` **string** descending | Lexical order on `MM/DD/YYYY` is wrong across years; modern path orders by real `DATE` (same result for current data). |
| 8 | `GET /api/loans` `borrowerName` comes from the denormalized `CDW_LN_ACCT.BORR_FST_NM/BORR_LST_NM`, not `CDW_BORR_MSTR` | Modern path uses the borrower FK; migration flags any mismatch. |
| 9 | `GET /api/borrowers` returns `"loans": null`; `GET /api/borrowers/{id}` populates `loans` | Preserved. |
| 10 | Full name: `First M. Last`, or `First Last` when middle initial is `NULL` | Preserved. |
| 11 | README documented `GET /api/payments/loan/{loanId}`; the real route is `GET /api/loans/{loanId}/payments` | README fixed. |
| 12 | `pom.xml` had a malformed `<relativeTo/>` tag (build failed) and `./mvnw` scripts were missing | Fixed to `<relativePath/>`; wrapper scripts added. |
