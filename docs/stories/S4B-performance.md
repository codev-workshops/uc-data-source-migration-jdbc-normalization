# S4B: performance benchmark (bonus B3)

**Branch:** `feature/rakhitha/s4b-performance` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Design:** proposal section 7.8 · **Report:** `docs/test-reports/04b-performance/README.md`

*As a* reviewer, *I want* the legacy and modern data sources timed on a realistic volume, after proving the migrated
data is correct, *so that* the performance claims of the migration rest on verified data.

## What changed

| Item | Change |
|---|---|
| `perf.PerfDataGenerator` (test) | Legacy-format rows only (VARCHAR, `MM/dd/yyyy`, comma amounts, short codes), fixed seed `20251202`, about 3% blank optional values (half `NULL`, half `''`), varied statuses, 12 monthly payments per loan across 2023–2025. Tiers: small (1,000 / 20 / 2,000 / 24,000, default) and medium (5,000 / 50 / 10,000 / 120,000) |
| `perf.SchemaPerformanceBenchmarkTest` (test, `@Tag("performance")`) | P1 generate, P2 run the real `--migrate`, P3 verify (zero rejections, no data-quality findings, KL9/D4/I1–I11/DQ1 pass, 50-loan/50-borrower DTO sample plus both lists compared legacy vs modern, Q3 answers equal), P4 measure: 5 warm-ups, 30 runs, alternating order, median/p95/max. V1 legacy, V2 legacy + `perf/legacy-indexes.sql`, V3 modern. Q1 API, Q2 key lookups, Q3 typed queries, Q4 table size and migration time. Writes `target/perf/<tier>/benchmark.md` and `.json` |
| `pom.xml` | Surefire excludes the `performance` tag; profile `performance` adds a failsafe execution in `verify`, after the default one, so the benchmark only runs once every other test has passed |
| `application-perf.properties` (test) | `app.perf.scale=small` (`-Dapp.perf.scale=medium` on demand), SQL logging off; file database `target/perf/db/loandb_perf-*` |
| `PerfDataGeneratorTest`, `PerfDataMigrationIT` | Default build: same seed gives the same rows, the documented sizes, most loans cross a year; generated data migrates with zero rejections and no findings (R4 test-data rule) |
| **C10 fix** (`RowContext.verbatim`, `apiCode`, mapping, D4) | See below |
| `NullableFieldContractIT` | New contract test, see below |
| `MigrationEdgeCaseIT` | Trim/blank test now uses one column of each kind: trimmed, blank-to-`NULL`, kept as stored |
| Proposal (C10, change-log types, R4), transition architecture, plan | Documented |

## Finding: blank and padded text changed the API (C10)

The first benchmark run stopped in P3, before any timing, with one discrepancy: a borrower whose legacy
`BORR_EMP_STAT` is `''` returned `"employmentStatus": ""` in legacy and `null` in modern. The strict mapping (C1) trimmed
text and turned blanks into `NULL`, but legacy returns the stored text unchanged. The seed data has no blank or padded
values, so S0 to S4 could not see it. Affected: `email`, `employmentStatus`, `phone`, `city`, `state`, the full name
(middle initial), the property address fields, and `propertyType` (`''` became `"Unknown"`).

Decision (Rakhitha, option A): keep API text exactly as stored, document it and test every nullable field.
- 13 API text columns are copied verbatim (no trim, no blank-to-`NULL`); a blank `PROP_TYP_CD` is kept as stored, any
  other value is still mapped (C5). Each blank or padded value is logged as `KEPT_AS_STORED`.
- D4 now compares the copied loan names with the borrower master exactly, so a padded master name stops the run
  (legacy shows the copy, modern would show the master).
- Columns the API does not return keep the C1 trim and blank-to-`NULL` rules.

`NullableFieldContractIT` (211 cases) reads every non-key column from `schema-legacy.sql` and sets it, on every row, to
`NULL`, `''` and whitespace, and the 13 API text columns also to padded text. Each case migrates with the real utility,
then calls all five operations for every loan and borrower on the legacy and the modern service and compares them; only
ID1/ID2 may differ, and a failure on one side only is a break. A `NOT NULL` column must instead give exactly its
`MISSING_REQUIRED` rejections and nothing committed; `BORR_REC_TYP` and the copied names must stop on KL9 / D4.
Reverting the fix for `email` and `PROP_TYP_CD` makes 5 cases fail with the exact differences above.

## Results

- `./mvnw clean verify -Pperformance`: 76 unit and 356 integration tests (211 of them `NullableFieldContractIT`), then the benchmark, 0 failures. The default build (`./mvnw verify`) skips the benchmark.
- P3 on the small tier: exit 0, 0 rejections, 0 data-quality findings, every check passed; the DTO sample had 0 discrepancies (only approved ID1 and, from cross-year payment dates, ID2).
- Timings in milliseconds (ms), median of 30 runs (full table with p95 and max, and the analysis, in the report):

| Operation | V1 legacy (ms) | V2 legacy + indexes (ms) | V3 modern (ms) |
|---|---|---|---|
| `getPaymentsByLoan` | 2.95 | 0.37 | 0.99 |
| `getLoanById` | 0.35 | 0.25 | 0.86 |
| `getAllLoans` (2,000) | 4.72 | 4.39 | 9.05 |
| Payments in a 30-day date range (Q3) | 11.55 | 11.58 | 1.03 |

- Reading: typed dates make date-range queries about 11x faster, and indexes help legacy on loan-number lookups more than
  the modern JPA path, whose entity mapping and lazy loading cost about 0.5 ms per call. Full explanation: "Analysis" in the report. Payments table: 3.65 MB legacy,
  3.10 MB modern. `--migrate` on 27,020 rows: about 35 s (backup, migration, I1–I11, DQ1 and reports).
- Recommendations for S5: fetch joins or DTO projections for the modern single-record and list reads.

## Deviations

- Q4 reports H2 `DISK_SPACE_USED` per table; H2 does not report index size separately, so the V2 index cost is not shown.
- The DTO sample is 50 loans (with payments) and 50 borrowers plus both lists, instead of every record; correctness of
  every row is already checked by I6 inside `--migrate`.
- The medium tier is supported (`-Dapp.perf.scale=medium`) but not part of the committed report, as planned (on demand).
