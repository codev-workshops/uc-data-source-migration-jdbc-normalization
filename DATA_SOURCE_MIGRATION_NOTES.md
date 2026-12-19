# Data Source Migration Notes

The loan-service app now reads the modern normalized schema (`borrowers`, `loan_products`, `loan_accounts`, `payments`) instead of the legacy `CDW_*` tables. The REST API contract is unchanged, and golden-file tests prove it.

## Task mapping (`docs/MIGRATION_TASKS.md`)

| Task | Delivered in |
|------|--------------|
| 1. Modern schema and entities | `src/main/resources/schema-modern.sql`, `entity/{Borrower,LoanProduct,LoanAccount,Payment}.java`, `repository/{Borrower,LoanProduct,LoanAccount,Payment}Repository.java` |
| 2. Data migration | `migration/LegacyDataMigrationService.java`, `LegacyValueParser.java`, `LegacyCodes.java`, `MigrationReport.java`, `MigrationStartupRunner.java` |
| 3. Rewire application | `service/ModernLoanReadSource.java`, routed through `service/LoanService.java` (controllers and DTOs unchanged) |
| 4. Validation tests | `src/test/resources/golden/*.json`, `GoldenApiResponseTest`, `LegacyDataMigrationServiceTest`, `LegacyValueParserTest`, `NotFoundBehaviourTest` |
| 5. Documentation | this file, updated `application.properties`, legacy classes marked `@Deprecated`, `README.md` endpoint fix |
| Bonus: dual-read mode | `service/{LoanReadSource,LegacyLoanReadSource,ReadMode,ReadModeHolder,ShadowReadComparator}.java`, `controller/ReadModeAdminController.java`, `ReadModeAdminTest`, `ReadModeConfigTest`, `ShadowReadComparatorTest`, `ReadModeTest` |
| Bonus: data validation queries | `src/main/resources/reconciliation/reconciliation.sql`, `ReconciliationQueriesTest` |
| Bonus: performance comparison | `src/test/java/com/workshop/loanservice/benchmark/` (`SchemaQueryBenchmark`, `QueryPairEquivalenceTest`, `BenchmarkDatabase`, `QueryPair`) |

## Decisions

### Single H2 database with both schemas (not a second DataSource)
Both `schema-legacy.sql` and `schema-modern.sql` load into the one in-memory H2 database through `spring.sql.init.schema-locations`. The legacy seed data loads from `data-legacy.sql`. The table names don't collide (`CDW_*` vs. lowercase modern names).

| | Single DB, both schemas (chosen) | Separate second DataSource |
|---|---|---|
| Config | Spring Boot auto-configuration unchanged | Two `DataSource`s, two `EntityManagerFactory`s, two transaction managers, `@EnableJpaRepositories` split by package |
| Migration | One `@Transactional` covers reads and writes | Cross-database copy with no shared transaction (needs chained transaction managers or compensation) |
| Reconciliation | Plain SQL joins and sums across both schemas | Needs app-side comparison |
| Realism | Less realistic: a real legacy data warehouse is usually a separate server | Matches the production shape |
| Workshop fit (45 min) | Good | Too much setup risk |

To move to separate databases later, split the `Legacy*` repositories and entities into their own `@EnableJpaRepositories` and `EntityManagerFactory`. The migration service only depends on repository interfaces, so its code stays the same.

### Build fix: `pom.xml` `<relativePath/>`
The parent POM had `<relativeTo/>`, which isn't a valid Maven element, so Maven rejected the POM and nothing built. It's now `<relativePath/>`. The repo also had no Maven wrapper script, so `mvnw` and `mvnw.cmd` (wrapper 3.3.4, Maven 3.9.6) were added and `./mvnw test` works.

### `payments.external_id`
The API exposes `paymentId` values such as `PMT-2025120003` (legacy `PMT_SEQ_NBR`). The target DDL gave `payments` only an auto-increment `id`, which would have changed the API contract. `schema-modern.sql` adds `external_id VARCHAR(20) UNIQUE NOT NULL` to keep the legacy key. This column is also the natural key used for duplicate detection. `data/modern-schema/modern_tables.sql` is left as originally delivered for reference.

### Code values stored per the mapping doc; labels applied in the service
The modern tables store the expanded values from `column_mappings.md` (`ACTIVE`, `CLOSED`, `REGULAR`, `POSTED`, `NSF`, `Single Family`, ...). `ModernLoanReadSource` maps them to the labels the API has always returned (`Active`, `Regular`, `Posted`, `Non-Sufficient Funds`, `Single Family Residence`, `Multi-Family Residence`). Unknown values pass through unchanged, as legacy did with unknown codes, and a null value becomes `"Unknown"`.

### `ddl-auto=validate`
Changed from `none` so Hibernate checks every entity mapping (legacy and modern) against the SQL-created tables at startup.

## Migration behaviour (`LegacyDataMigrationService`)

- **Runs** at startup through `MigrationStartupRunner`. Set `loanservice.migration.run-on-startup=false` to turn it off. It's one transaction and processes tables in parent → child order: borrowers, products, loan accounts, payments.
- **Idempotent:** a row whose natural key already exists in the modern table is skipped (`borrowers.external_id`, `loan_products.code`, `loan_accounts.account_number`, `payments.external_id`). Re-running inserts nothing (5/5/5/10 skipped).
- **Keys are trimmed:** if two legacy keys become identical once surrounding spaces are removed (`"B-1"` and `"B-1 "`), both rows are rejected instead of being merged into one. Their child rows are then rejected as orphans.
- **Type conversion:** `LegacyValueParser`:
  - Amounts: commas removed, then parsed to `BigDecimal` (`"1,487.02"` → `1487.02`). Badly grouped values such as `"12,34.5"` are rejected.
  - Dates: strict `MM/dd/uuuu` (`02/30/2020` and ISO strings are rejected). Timestamps are the date at midnight.
  - Numbers must fit their modern `DECIMAL(p,s)` column. Extra decimal places (`"100.125"` into `DECIMAL(10,2)`) or too many integer digits reject the row. Otherwise H2 would silently round the value, or fail the insert and roll back the whole migration.
  - Integers and decimals are parsed strictly.
- **Nulls:** blank or whitespace becomes `NULL`. Optional columns accept `NULL`.
- **Malformed data:** an unparseable value, a missing required value (any `NOT NULL` modern column), or an unknown `PROD_STAT_CD` rejects the whole row. The row is reported in `MigrationReport.errors` as `table[legacyKey]: COLUMN='value': reason`, and the remaining rows still migrate. Rows are never partly written.
- **Foreign keys:** looked up by natural key: `BORR_ID` → `borrowers.external_id`, `PROD_CD` → `loan_products.code`, `LN_ACCT_NBR` → `loan_accounts.account_number`. A child row whose parent isn't in the modern schema (missing or rejected) is rejected as an orphan.
- **Denormalized borrower fields** in `CDW_LN_ACCT` (`BORR_FST_NM`, `BORR_LST_NM`, `BORR_SSN_LST4`) are dropped. The loan's borrower name now comes from the `borrowers` row. For the seed data the result is the same.
- **Dropped columns:** `BORR_REC_TYP` (as the mapping doc specifies).

## Dual-read mode (bonus)

A runtime feature flag chooses which source serves API reads. `LoanService` no longer reads data itself; it routes each call to a `LoanReadSource`:

| Mode | Served from | Notes |
|---|---|---|
| `MODERN` (default) | `ModernLoanReadSource`: modern tables | The migrated path described above. |
| `LEGACY` | `LegacyLoanReadSource`: `CDW_*` tables | The original `LoanService` code, kept verbatim, including its lenient parsing and **string-based payment date sort**, so switching back reproduces the old behaviour exactly (a true rollback, not a re-implementation). |
| `SHADOW` | Legacy (the trusted source) | Also reads modern and compares the two. The response is always legacy's. |

- **Startup value:** `loanservice.read-mode=modern|legacy|shadow` (case-insensitive; an invalid value fails startup).
- **Runtime switch:** `PUT /admin/read-mode?mode=legacy`. `GET /admin/read-mode` returns the mode and shadow statistics; `DELETE /admin/read-mode/shadow-stats` resets them. An invalid or missing mode returns 400 and leaves the mode unchanged. The flag is an `AtomicReference` in `ReadModeHolder`, so a switch applies to the next request without a restart.
- **Admin endpoint security:** enabled by `loanservice.read-mode.admin-enabled=true` (on in `application.properties`). It has **no authentication**, which is acceptable only for the workshop. Outside it, set the property to `false` (the controller bean is then not created and the path returns 404), or put it behind Spring Security / Actuator.
- **Shadow comparison (`ShadowReadComparator`):**
  - Both DTO results are converted to JSON trees and compared with numbers by value, so legacy `285000` equals modern `285000.00`.
  - Two exceptions count as a match (both are HTTP 500). One side failing while the other succeeds is a mismatch.
  - A mismatch is logged at `WARN` and counted; the last 20 are kept with the operation name and both payloads.
  - A shadow-side exception or comparison failure never changes the response; the legacy result is returned or the legacy exception rethrown.
- **Transactions:** `LoanService` is deliberately not `@Transactional`. Each source has its own read-only transaction, so an exception in the shadow read cannot mark the served read's transaction rollback-only.
- **Cost of SHADOW:** every request reads both schemas (about 2x database work). Use it for verification windows, not permanently.
- **Expected SHADOW mismatches:** none on the seed data. Payment lists that span a year boundary will differ, because legacy sorts date strings and modern sorts the DATE column; that difference is the intended fix.

## Reconciliation queries (bonus)

`src/main/resources/reconciliation/reconciliation.sql` holds plain H2 SQL that compares the legacy and modern tables after migration. It is not run at startup.

**How to run:** start the app, open `http://localhost:8080/h2-console` (JDBC URL `jdbc:h2:mem:legacydw`, user `sa`, no password), and paste the file or a single block. Each block starts with `-- @check <id> <kind>`:
- `CHECK`: returns no rows when legacy and modern agree. Each row is one problem.
- `SUMMARY`: always returns rows, for side-by-side reading.
- `INFO`: findings to review that are not migration errors.

| Block | Kind | What it verifies |
|---|---|---|
| `C1_row_counts` / `C1_row_count_mismatch` | SUMMARY / CHECK | Row counts per table pair (5/5/5/10 on the seed data). |
| `C2_missing_or_extra_rows` | CHECK | Rows on one side only, matched by natural key. |
| `C3_<table>_columns` (4 blocks) | CHECK | Every migrated column equals its converted legacy value. Output: key, column, legacy value, modern value. `ssn_hash` values are shown as `<redacted>`. |
| `C4_amount_totals` / `C4_amount_total_mismatch` | SUMMARY / CHECK | Sum of each of the 13 money columns (payments `total_amount` = 17,536.42). |
| `C4_payments_per_loan_mismatch` | CHECK | Payment count, total and late fees per loan. Catches a payment moved to the wrong loan, which table-wide sums miss. |
| `C5_foreign_key_mismatch` | CHECK | Each modern foreign key points at the parent named in the legacy row. |
| `C6_payment_total_rules` | CHECK | Totals not recalculated from components and late fees not added to totals. |
| `C7_payment_components_differ` | INFO | Principal + interest + escrow ≠ total. Expected: the 2 `LN-2019-00142` payments (difference −400.00). |
| `C7_denormalized_name_drift` | INFO | Borrower names copied into `CDW_LN_ACCT` that disagree with `CDW_BORR_MSTR`. Expected: none. |
| `C7_legacy_values_migration_would_reject` | INFO | Legacy values the migration rejects: missing required values, bad amount/number/date formats, unknown `PROD_STAT_CD`, orphan child rows. Expected: none. |

**Design notes**
- Legacy values are converted in SQL with the same rules as `LegacyValueParser` (trim, blank to `NULL`, commas removed, `PARSEDATETIME(x, 'MM/dd/yyyy')`, code expansion from the mapping doc). Comparisons use `IS DISTINCT FROM`, so `NULL` vs value is a difference and numbers compare by value.
- Legacy values are cast to `DECIMAL(20, 6)`, wider than any modern column, so rounding during migration would show up as a difference.
- The SQL is independent of the Java migration code. A bug in `LegacyValueParser` would not hide itself.
- The queries stay fast at volume. `C2` uses `EXCEPT`, `C4_payments_per_loan_mismatch` groups one combined pass, and the `C7` orphan checks use `NOT IN` over an uncorrelated subquery. A join or `NOT EXISTS` on `TRIM(legacy key)` cannot use the primary-key index and was quadratic: `C2` took 31 s at 20,000 payments before the rewrite and 0.14 s after.
- `C3`/`C4` assume legacy values parse; a malformed legacy value makes those blocks fail with a conversion error. Run `C7_legacy_values_migration_would_reject` first in that case. Its date check is format-only; impossible dates such as `02/30/1980` are rejected by the migration and then show in `C2` as missing in modern.
- H2-specific functions: `PARSEDATETIME`, `REGEXP_LIKE`. Porting to another database means swapping those two.
- No semicolons appear inside comments, so the file can be pasted whole into the console.

## Performance comparison (bonus)

A SQL-level benchmark of the legacy VARCHAR schema against the typed modern schema. API-level timing was left out on purpose.

**How to run:** `./mvnw test -Dtest=SchemaQueryBenchmark -Dbenchmark=true` takes about 50 s and writes `target/benchmark-results.md`. Optional settings: `-Dbenchmark.sizes=1000,10000,100000`, `-Dbenchmark.warmup=10`, `-Dbenchmark.runs=30`. Without `-Dbenchmark=true` the class is skipped, so `./mvnw test` stays fast.

**Method**
- `BenchmarkDatabase` builds a separate in-memory H2 database, so the app's data is untouched. It loads both schema files and generates typed modern rows at each size, with borrowers at 1/100 and loans at 1/10 of the payment count. It then derives the legacy rows from them in the legacy formats: `MM/DD/YYYY` dates, comma amounts and short codes.
- Before timing, every `CHECK` block of `reconciliation.sql` must return no rows, and every query pair must return identical results. Both schemas therefore hold the same data and answer the same question.
- `QueryPair` defines 8 questions. The legacy SQL converts strings exactly as the migration does (`PARSEDATETIME`, `REPLACE` + `CAST`).
- Each query runs 3 ways: legacy, legacy plus indexes, and modern. "Legacy plus indexes" adds the modern schema's index set on the matching legacy columns. It separates what typed columns buy from what indexes buy.
- Each measurement is 10 warm-up runs followed by 30 timed runs. The report gives the median and the 95th-percentile time, plus H2's chosen access path from `EXPLAIN`.
- **H2 result reuse:** H2 reuses the result of an identical repeated query on unchanged tables, so a naive loop measures about 0.04 ms at any size. Each run therefore adds a different no-op predicate (`<n> > 0 AND`), and the connection sets `QUERY_CACHE_SIZE=0`.

**Results at 100,000 payments (10,000 loans, 1,000 borrowers)**

Median ms from two runs on the workshop VM (H2 2.2.224, Java 17). The ratios are legacy time ÷ modern time.

| Query | Legacy | Legacy + indexes | Modern | Legacy ÷ modern | Legacy + indexes ÷ modern |
|---|---|---|---|---|---|
| Payments in a date range (count + sum) | 46–58 | 47–53 | 3.3–3.8 | 14–15x | 14x |
| 20 most recent payments | 58–63 | 61–69 | 11 | 5.5x | 6x |
| Payments above 1,000 (count) | 25 | 24–25 | 7–9 | 3–3.5x | 3x |
| Sum of payment totals and late fees | 35–41 | 38–39 | 13–21 | 2–2.7x | 2–3x |
| Top 10 active loans by amount paid (join + group) | 125–134 | 95–102 | 81–98 | 1.5x | 1–1.3x |
| One loan's payments, newest first | 5.2–5.4 | 0.02–0.04 | 0.05–0.13 | 40–114x | under 1x |
| One borrower and their loans (join) | 4.1–4.4 | 0.03–0.08 | 0.02–0.04 | 108–223x | 1–2x |
| Active loans 15+ days delinquent (10,000 loans) | 1.0–1.1 | 1.5 | 1.2–1.4 | about 1x | about 1x |

**Findings**
- **Typed dates give the biggest real gain.** The 2025 range query is 14–15x faster because H2 uses `idx_payments_date`. An index on the legacy `PMT_DT` string can't help: `MM/DD/YYYY` doesn't sort chronologically, so every row must be parsed. Sorting for "latest 20" is about 5.5x faster for the same reason.
- **Typed amounts are 2–3.5x faster** for sums and filters, because no row needs `REPLACE` + `CAST`.
- **The 40–220x gaps on key lookups come from indexing, not typing.** The legacy schema has no index on `CDW_PMT_HIST.LN_ACCT_NBR` or `CDW_LN_ACCT.BORR_ID`. With the same indexes, legacy matches modern. The ratio range is wide because the modern times are under 0.15 ms and so are noisy.
- **Joins with grouping gain only 1–1.5x,** and none on integer and status filters over 10,000 loans.
- **Smaller sizes:** at the seed size (5/5/5/10) and at 1,000 payments every query is under 2 ms, so this is about scale, not the workshop API. The 10,000-row results showed garbage-collection noise in the p95 column.
- **Possible follow-up, not done here:** "latest 20" still scans `payments`, because the tie-breaker `ORDER BY payment_date DESC, external_id DESC` can't use the single-column date index. An index on `(payment_date, external_id)` would turn it into an index read.

**Caveats:** this is in-memory H2 on one thread with synthetic data. It uses a plain timing loop, not JMH, because JMH couldn't be downloaded (Maven Central returned HTTP 429). Absolute times vary between runs and machines. The ratios are what matter, and the typed-column ratios were stable across runs.

## Edge cases preserved

| Edge case | Handling |
|---|---|
| `LN-2019-00142` payment totals | `PMT-2025120001` and `PMT-2025110001` record `total_amount = 1,487.02`, but principal + interest + escrow = 1,887.02. Totals are **copied as recorded and never recalculated**; the discrepancy belongs to the source data and is asserted in a test. |
| Late fees | Kept in their own `late_fee` column and not added to `total_amount` (`PMT-2025110003`: total 1,077.05, late fee 47.50). |
| Payment ordering | Legacy sorted the `MM/DD/YYYY` *strings* descending, which is wrong across years (`01/15/2026` < `12/15/2025`). The modern query sorts by the real `payment_date DATE` column (ties broken by `id`). The seed data is all from 2025, so the golden output is unchanged; `paymentsSortByRealDateAcrossYears` covers the fix. |
| Date format in API | `LocalDate` values are formatted back to `MM/dd/yyyy` strings, so DTOs keep `String` date fields. |
| Missing middle initial | `"Robert Williams"` (no stray `" ."`). Blank legacy initials are stored as `NULL`. |
| Blank amounts | Stored as `NULL`. The API still returns `0` (`ModernLoanReadSource.zeroIfNull`), matching legacy `parseLegacyAmount`. |
| Blank status/type | Stored as `NULL`. The API returns `"Unknown"`. |
| Unknown loan/borrower id | Still throws `RuntimeException` and returns HTTP 500 (`NotFoundBehaviourTest`). An unknown loan's payment list is still `[]`. |
| `VA30` minimum amount `"0"` | Migrated as `0`, not treated as blank. |
| Numeric scale | `DECIMAL(12,2)` returns `285000.00` where legacy returned `285000`. The value is the same; only the JSON text differs. The golden test compares numbers by value. This is the only intentional difference in API output. |
| Response ordering | Lists are ordered by modern `id`, which follows the legacy insertion order the old `findAll()` returned. |

## Verification

```bash
./mvnw test
```

- `GoldenApiResponseTest`: 17 MockMvc cases cover all 5 endpoints (both list endpoints, plus each of the 5 loans, 5 loans' payments and 5 borrowers), compared with `src/test/resources/golden/`. The golden files were captured from the legacy implementation before the rewire. Each case runs in all 3 read modes (51 cases); in `SHADOW` it also asserts no mismatch was recorded.
- `LegacyDataMigrationServiceTest` covers:
  - 5/5/5/10 row counts matching the legacy tables
  - column sums matching legacy for every amount column
  - `LN-2019-00142` totals copied as-is and late fees kept separate
  - foreign key resolution
  - idempotent re-run
  - malformed and orphan rows rejected
  - DATE ordering
- `LegacyValueParserTest`: unit tests for parsing, null handling and code expansion.
- `NotFoundBehaviourTest`: real HTTP 500 for unknown ids, in every read mode.
- `ReadModeAdminTest`: runtime switching through `/admin/read-mode`. It changes one legacy payment status after migration so the sources differ, then checks MODERN/LEGACY responses, SHADOW serving legacy and recording the mismatch, stats reset, and 400 for bad input.
- `ReadModeConfigTest`: startup mode from `loanservice.read-mode`; admin endpoint absent (404) when disabled.
- `ReconciliationQueriesTest`: runs every block of `reconciliation.sql` on the migrated database. All `CHECK` blocks return no rows, counts and sums match, and `INFO` blocks return only the expected rows. It then changes data the way a faulty migration could and asserts that the right block reports it: a changed amount, a payment on the wrong loan, missing and extra rows, a recalculated total, a late fee added to a total, a changed code and date, and bad legacy values. Each change is rolled back.
- `QueryPairEquivalenceTest`: on 1,000 generated payments, every reconciliation `CHECK` is empty and every benchmark query pair returns identical results, with and without the extra legacy indexes. This keeps the benchmark comparing like with like.
- `ShadowReadComparatorTest`, `ReadModeTest`: unit tests for comparison rules, failure isolation, the 20-entry mismatch buffer, and mode parsing.

`src/test/resources/config/application.properties` gives each test Spring context its own in-memory database. Otherwise the MOCK and RANDOM_PORT contexts would both run the schema scripts against the shared `legacydw` database and fail with "table already exists".

## Cleanup status

`Legacy*` entities and repositories are marked `@Deprecated` and kept, because the migration and the `LEGACY`/`SHADOW` read modes read from them. Once the legacy source is retired, remove them along with `LegacyLoanReadSource`, `ShadowReadComparator`, the read-mode flag and admin controller, `schema-legacy.sql`, `data-legacy.sql` and the migration package.
