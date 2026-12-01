# Data Bug Analysis: Lexicographic Comparison of VARCHAR Numeric/Date Columns

## Root cause

Every column in the legacy CDW tables (`CDW_LN_ACCT`, `CDW_PMT_HIST`, `CDW_BORR_MSTR`, `CDW_LN_PROD`)
is `VARCHAR`, and the JPA entities map them as `String`. Any SQL `ORDER BY`, `<`, `>` or `BETWEEN`
on those columns is therefore a **string (lexicographic) comparison**:

| Values | Lexicographic result | Correct result |
|---|---|---|
| `'99.50'` vs `'1,000.00'` | `'99.50'` is greater (`'9'` > `'1'`) | 1,000.00 is greater |
| `'10.000'` vs `'5.000'` (rate) | `'10.000'` is smaller | 10 is greater |
| `'01/15/2026'` vs `'12/01/2025'` | `'01/15/2026'` sorts first (earliest) | 01/15/2026 is later |

Amounts additionally contain thousands separators (`'271,432.56'`), so a plain `CAST` fails;
dates are `MM/DD/YYYY`, so year is the least significant part of the string.

## Repository audit

`src/main/java/com/workshop/loanservice/repository/`

| Repository | Method | Column(s) | Numeric/date comparison? | Status |
|---|---|---|---|---|
| `LegacyPaymentRepository` | `findByLoanAccountNumberOrderByPaymentDateDesc` | `PMT_DT` (MM/DD/YYYY) | **Yes — ORDER BY string date** | **Bug, fixed** |
| `LegacyPaymentRepository` | `findByLoanAccountNumber` | `LN_ACCT_NBR` | No (equality on ID) | OK (unordered) |
| `LegacyLoanAccountRepository` | `findByBorrowerId` | `BORR_ID` | No (equality on ID) | OK |
| `LegacyLoanAccountRepository` | `findByStatusCode` | `LN_STAT_CD` | No (equality on code) | OK |
| `LegacyLoanAccountRepository` | `findByProductCode` | `PROD_CD` | No (equality on code) | OK |
| `LegacyBorrowerRepository` | `findByStatusCode` | `BORR_STAT_CD` | No (equality on code) | OK |
| `LegacyBorrowerRepository` | `findByLastNameIgnoreCase` | `BORR_LST_NM` | No (text) | OK |
| `LegacyLoanProductRepository` | *(JpaRepository defaults only)* | — | No | OK |

Only one existing query was affected (`getPaymentsByLoan` → payment history order). Latent risk:
inherited `findAll(Sort)` / `Pageable` sorting on any amount/date property (e.g. `Sort.by("currentBalance")`)
would also sort lexicographically; use the typed queries below instead.

Seed data (`data-legacy.sql`) currently contains no `'N/A'`, blank or non-numeric values in
amount/rate/date columns (one `NULL` in `BORR_MID_INIT`/`BORR_ADDR_LN2`, both text), but the
queries guard against them since real legacy extracts commonly contain them.

## Fixes

### Date ordering — `LegacyPaymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc`

Replaced the derived query with a native `@Query` (same signature, so `LoanService.getPaymentsByLoan`
is unchanged) that reorders `MM/DD/YYYY` to ISO `YYYY-MM-DD` before sorting:

```sql
ORDER BY CASE WHEN REGEXP_LIKE(PMT_DT, '^[0-9]{2}/[0-9]{2}/[0-9]{4}$')
              THEN SUBSTR(PMT_DT,7,4) || '-' || SUBSTR(PMT_DT,1,2) || '-' || SUBSTR(PMT_DT,4,2) END
         DESC NULLS LAST, PMT_SEQ_NBR DESC
```

### Numeric comparison — REPLACE commas, then CAST to DECIMAL

Pattern (shared via interface constants in each repository):

```sql
CASE WHEN REGEXP_LIKE(REPLACE(TRIM(col), ',', ''), '^-?[0-9]+(\.[0-9]+)?$')
     THEN CAST(REPLACE(TRIM(col), ',', '') AS DECIMAL(15,2)) END
```

New queries:

| Repository | Method | Column | Precision |
|---|---|---|---|
| `LegacyLoanAccountRepository` | `findByCurrentBalanceGreaterThan(BigDecimal)` | `LN_CURR_BAL` | `DECIMAL(15,2)` |
| `LegacyLoanAccountRepository` | `findAllByOrderByCurrentBalanceDesc()` | `LN_CURR_BAL` | `DECIMAL(15,2)`, `NULLS LAST` |
| `LegacyLoanAccountRepository` | `findByOriginalAmountGreaterThan(BigDecimal)` | `LN_ORIG_AMT` | `DECIMAL(15,2)` |
| `LegacyLoanAccountRepository` | `findByInterestRateGreaterThan(BigDecimal)` | `LN_INT_RT` | `DECIMAL(8,3)` (keeps `4.750`) |
| `LegacyPaymentRepository` | `findByTotalAmountGreaterThan(BigDecimal)` | `PMT_AMT` | `DECIMAL(15,2)` |

## Edge cases

| Input | Behaviour |
|---|---|
| `NULL` | Converts to `NULL`: never matches a `>` threshold; sorted last (`NULLS LAST`) |
| `''` / whitespace | `TRIM` → empty → fails regex → `NULL` (as above) |
| `'N/A'` / other text | Fails regex → `NULL`; avoids the H2 `CAST` error that would abort the whole query |
| `'1,000.00'` | Commas removed → `1000.00` |
| Malformed date (not `NN/NN/NNNN`) | Sort key `NULL` → listed after valid dates |
| Equal sort keys | Deterministic tie-break (`PMT_SEQ_NBR DESC`, `LN_ACCT_NBR`) |

Native queries use H2 functions (`REGEXP_LIKE`, `SUBSTR`, `||`); `REGEXP_LIKE` is also available in
Oracle/MySQL 8, but would need adjustment for other databases.

## Test coverage

`src/test/java/com/workshop/loanservice/LegacyRepositoryQueryTest.java` (`@DataJpaTest`, seed data +
per-test edge-case rows):

- Balance threshold 500 returns `'1,000.00'` but not `'99.50'`, `'N/A'`, blank or `NULL`.
- Comma-formatted seed balances (`'312,876.43'`, `'498,123.78'`) compared against 300,000.
- Descending balance order is numeric across all seed + test rows; non-numeric rows last.
- `LN_ORIG_AMT`, `LN_INT_RT` (`'10.000'` > `'5.000'`) and `PMT_AMT` thresholds are numeric.
- Payment dates order `01/15/2026`, `12/01/2025`, `11/15/2025`, then `NULL` (across the year boundary).

## Durable fix

These queries are a stopgap: they cannot use indexes and repeat parsing on every query. The durable
fix is migrating to typed columns (`DECIMAL`, `DATE`) per [`data/mappings/column_mappings.md`](data/mappings/column_mappings.md)
(e.g. `LN_CURR_BAL` → `loan_accounts.current_balance DECIMAL(12,2)`, `PMT_DT` → `payments.payment_date DATE`),
after which plain derived queries (`findByCurrentBalanceGreaterThan`, `OrderByPaymentDateDesc`) are correct.

## Build note

`pom.xml` used the invalid tag `<relativeTo/>` in `<parent>`, which made Maven reject the POM; it is
corrected to `<relativePath/>` so `mvn test` can run.
