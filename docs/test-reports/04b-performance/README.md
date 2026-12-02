<!-- Copied from target/perf/small/benchmark.md (regenerate with ./mvnw verify -Pperformance). -->

# Performance benchmark, tier `small`

Data: 1,000 borrowers, 20 products, 2,000 loans, 24,000 payments; seed 20251202.

## P3 verification (before any timing)

- Migration: exit 0, 0 rejections, 0 data-quality findings; checks KL9-REC-TYPE, D4-COPIED-NAMES, I1, I2, I3, I4, I5, I6, I7, I8, I10, I11, DQ1, I9 passed.
- DTO sample (50 loans with payments, 50 borrowers, both lists): 0 discrepancies; approved differences {ID1=2156, ID2=45}.
- Q3: legacy and modern queries return the same answer.

## Timings (ms, median / p95 / max of 30 runs after 5 warm-ups)

V1 legacy as is; V2 legacy plus equivalent indexes (`perf/legacy-indexes.sql`); V3 modern. Speed-up is the legacy median divided by the modern median: above 1x the modern side is faster.

| Group | Operation | V1 legacy | V2 legacy + indexes | V3 modern | Modern speed-up vs V1 | vs V2 |
|---|---|---|---|---|---|---|
| Q1 API | getLoanById | 0.35 / 0.48 / 0.49 | 0.25 / 0.50 / 0.51 | 0.86 / 0.95 / 1.01 | 0.4x | 0.3x |
| Q1 API | getPaymentsByLoan | 2.95 / 3.20 / 3.31 | 0.37 / 0.49 / 0.50 | 0.99 / 1.05 / 1.05 | 3.0x | 0.4x |
| Q1 API | getBorrowerById | 1.34 / 1.98 / 1.99 | 0.74 / 0.84 / 0.86 | 1.28 / 1.89 / 2.29 | 1.1x | 0.6x |
| Q1 API | getAllLoans | 4.72 / 5.86 / 6.34 | 4.39 / 4.54 / 4.66 | 9.05 / 9.89 / 18.70 | 0.5x | 0.5x |
| Q1 API | getAllBorrowers | 1.73 / 2.04 / 2.09 | 1.69 / 2.03 / 2.10 | 2.22 / 2.52 / 2.57 | 0.8x | 0.8x |
| Q2 key lookup | loan by number | 0.15 / 0.18 / 0.19 | 0.12 / 0.14 / 0.14 | 0.67 / 0.93 / 0.95 | 0.2x | 0.2x |
| Q2 key lookup | payments by loan | 2.73 / 2.87 / 2.89 | 0.26 / 0.30 / 0.36 | 0.53 / 0.60 / 0.68 | 5.2x | 0.5x |
| Q2 key lookup | loans by borrower | 0.61 / 0.84 / 0.99 | 0.22 / 0.31 / 0.33 | 0.62 / 0.76 / 0.79 | 1.0x | 0.3x |
| Q3 typed query | payments in a 30-day range | 11.55 / 13.40 / 19.35 | 11.58 / 15.03 / 17.85 | 1.03 / 2.16 / 2.31 | 11.3x | 11.3x |
| Q3 typed query | balance by loan status | 0.01 / 0.01 / 0.02 | 0.00 / 0.01 / 0.01 | 0.01 / 0.01 / 0.01 | 1.1x | 0.6x |
| Q3 typed query | loans over 30 days delinquent | 0.01 / 0.01 / 0.02 | 0.00 / 0.00 / 0.00 | 0.01 / 0.01 / 0.01 | 1.0x | 0.6x |
| Q3 typed query | active borrowers | 0.00 / 0.01 / 0.01 | 0.00 / 0.00 / 0.00 | 0.00 / 0.01 / 0.01 | 1.0x | 0.5x |

## Q4 storage and load

| Table | Bytes (H2 `DISK_SPACE_USED`) |
|---|---|
| `LEGACY.CDW_BORR_MSTR` | 176,626 |
| `LEGACY.CDW_LN_PROD` | 2,134 |
| `LEGACY.CDW_LN_ACCT` | 458,820 |
| `LEGACY.CDW_PMT_HIST` | 3,650,843 |
| `MODERN.borrowers` | 158,841 |
| `MODERN.loan_products` | 1,424 |
| `MODERN.loan_accounts` | 316,474 |
| `MODERN.payments` | 3,101,084 |

Generate and insert legacy rows: 711 ms. `--migrate` (backup, migrate, checks, reports): 34,974 ms, 773 rows/s.

## Environment

- Java 17.0.21.1 (OpenJDK 64-Bit Server VM)
- OS Linux 6.8.0-1060-aws
- CPU Intel(R) Xeon(R) Processor, 8 processors
- Max heap 8,028 MB
- H2 2.2.224, file database under `target/perf/db`
- JVM args [-XX:+IgnoreUnrecognizedVMOptions, -XX:+UnlockDiagnosticVMOptions, -XX:-UseBASE64Intrinsics]

Absolute numbers depend on this machine; compare variants, not machines.
