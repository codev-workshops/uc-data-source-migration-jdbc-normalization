# Loan Service: Transition Architecture (Migration)

**Status:** approved design from the migration proposal. Not implemented yet.
**State:** stories S0B to S5. Legacy and modern run side by side; the service can be switched between them; the data is moved by a separate utility.

---

## 1. Overview

```mermaid
flowchart LR
    Client["API client :8080"] --> CT["Controllers<br/>(inject LoanOperations)"]
    CT --> OPS{{"LoanOperations<br/>app.loan-service.mode"}}
    OPS -->|legacy| LAD["LegacyLoanServiceAdapter"] --> LS["legacy LoanService<br/>(logic UNCHANGED)"]
    OPS -->|modern| NS["service.LoanService<br/>(typed)"]
    OPS -->|migration| MLS{{"migration.parallelrun<br/>MigrationLoanService<br/>route · compare · time"}}
    MLS --> LS
    MLS --> NS
    LS --> LR["legacy repositories"] --> LDB[("H2 file loandb<br/>LEGACY schema<br/>read-only")]
    NS --> MR["modern repositories"] --> MDB[("H2 file loandb<br/>MODERN schema<br/>Flyway V1")]
    Admin["Operator 127.0.0.1:8081"] --> ADM["migration.admin<br/>route switch, metrics,<br/>integrity checks"]
    ADM --> MLS
    UT["java -jar loan-service.jar --migrate<br/>(separate process, no web server)"] -. read .-> LDB
    UT -. backup, write, check .-> MDB
```

## 2. Key principles

| Rule | Meaning |
|---|---|
| R1 | API responses stay identical (status, headers, body, order), except ID1 and ID2 |
| R2 | The original legacy logic is frozen; files are only moved (package/import lines change) |
| R3 | Go-live needs zero `MIGRATION_DISCREPANCY` logs during the parallel run |
| R4 | Go-live needs a flawless migration on the data being migrated; all test data migrates with zero rejections |
| One removable place | Everything migration-only lives under `com.workshop.loanservice.migration` and matching resource and test folders |

## 3. Database

- One H2 **file** database `./data/db/loandb` (ignored by git) with two schemas, `LEGACY` and `MODERN` (AS1).
- Two Spring data sources, two `EntityManagerFactory` beans, two transaction managers. The legacy data source is read-only.
- `LEGACY`: created by the unchanged `schema-legacy.sql` and `data-legacy.sql`.
- `MODERN`: created and versioned by **Flyway** (`V1__create_modern_tables.sql` = `modern_tables.sql` + `payment_id` + CHECK constraints). Flyway runs at server start in every mode, before Hibernate validation; `clean` is disabled.
- `mode=legacy` works even when `MODERN` is empty; `modern` and `migration` modes refuse to start on an empty `MODERN` schema.
- Tests use isolated in-memory databases.

## 4. Code structure (transition)

```
com.workshop.loanservice
├── controller/, dto/                      unchanged except the injected type
├── service/       LoanOperations, LoanService (NEW, typed)
├── entity/, repository/                   NEW typed model
├── config/        LoanServiceSelectionConfig, DataSourceConfig
├── legacy/        entity/, repository/, service/ (original, frozen), config/
└── migration/     REMOVABLE as one folder; nothing outside imports it
    ├── utility/      --migrate: runner, parsers, code mapper, payment IDs, change log, reconciliation, backup
    ├── parallelrun/  MigrationLoanService, MigrationRoute, metrics, comparator
    └── admin/        controller, loopback connector, Origin/token filter, integrity checks
resources: db/migration/V1__create_modern_tables.sql (permanent)
           migration/ (migration.properties, sql/reconciliation.sql, admin.html)
```

## 5. The migration utility (`--migrate`)

Same jar and main class; runs without a web server; the API server never migrates data.

```mermaid
flowchart TD
    A["Start --migrate"] --> B["Flyway: MODERN at V1?"]
    B --> C["Backup LEGACY + MODERN<br/>SCRIPT TO, manifest with hashes"]
    C -->|backup fails| X["Exit 1"]
    C --> D["Read legacy rows (JdbcTemplate)"]
    D --> E["Parse dates/amounts, map codes,<br/>resolve FKs, assign payment IDs"]
    E --> F["Insert parents first (one transaction)"]
    F --> G["Integrity checks I1–I11 + DQ1"]
    G -->|any failure| R["Rollback"] --> X
    G --> H["Commit, restart identity"]
    H --> I["Write report, change log,<br/>audit log, manifest"] --> Y["Exit 0"]
```

| Check | Proves |
|---|---|
| I1 | Row counts: legacy − rejected = modern |
| I2 | Amount totals equal after conversion |
| I3 | Status/type counts map correctly |
| I4 | Every loan has a borrower and product; every payment a loan |
| I5 | No empty required fields |
| I6 | Field-by-field equality per record |
| I7 | Zero unexplained rejections |
| I8 | Legacy unchanged (counts, totals, schema hash) |
| I9 | Identity sequences above the highest migrated ID |
| I10 | Payment ID kept exactly; `id` derived or logged as generated |
| I11 | Each foreign key points to the correct parent |
| DQ1 | Data-quality findings identical before and after (none introduced) |

**Rejections (R4):** only non-operational records with an approved reason (`DUPLICATE`, `INCOMPLETE_INACTIVE`, `OBSOLETE`). Any rejected operational record (loans `ACT`/`DFT`/`FRB`, their borrowers, products and payments) blocks go-live.

**Change log:** every non-standard change is one line in `migration-changes.csv` (`ID_GENERATED`, `BLANK_TO_NULL`, `TRIMMED`, `KEPT_AS_STORED`, `REJECTED`, `CHILD_OF_REJECTED`, `DUPLICATE_SKIPPED`, `ALREADY_MIGRATED_SKIPPED`, `DATA_QUALITY`). SSN, email and phone are masked.

**Audit:** `MIGRATION_AUDIT` writes to its own non-rotating file `logs/migration-audit.log`.

## 6. Backup and rollback

| Level | When | How |
|---|---|---|
| L1 | Error or mismatch during a run | Automatic transaction rollback |
| L2 | Problem found after a run | `--migrate --app.backup.restore-from=./backups/<run>` restores `MODERN` from the verified backup |
| L3 | API problem after switching | `mode=legacy` restart (original code); tagged redeploy as fallback |

## 7. Parallel run and runtime switching

`mode=migration` enables four routes, switched at runtime from the admin page without a restart:

| Route | Calls | Returns |
|---|---|---|
| `LEGACY_ONLY` | Legacy | Legacy |
| `BOTH_RETURN_LEGACY` | Both, compared | Legacy |
| `BOTH_RETURN_MODERN` | Both, compared | Modern |
| `MODERN_ONLY` | Modern | Modern |

- Each request reads the route once, so it never mixes routes.
- Differences are logged at `ERROR` as `MIGRATION_DISCREPANCY` (when enabled) and counted in metrics.
- The admin page listens only on `127.0.0.1:8081`, checks `Origin` and a token, and is absent in other modes.

## 8. Evidence and testing

- **S0 baseline:** golden files of every response (status, headers, body) recorded before any change.
- **After every story:** full replay; before/after reports with payloads and diffs in `docs/test-reports/`.
- **Comparisons:** always legacy first, transition second, final last.
- **Seed migration evidence:** report, change log, audit and manifest committed under `docs/test-reports/02-migration/`.
- **Gates:** `CleanMigrationGateIT` (R4), `DiscrepancyGateIT` (R3), `MigrationNotesCompletenessTest`, `CheckConstraintTest`, boundary tests.
- **Performance (on demand, `-Pperformance`):** generated legacy-format data (small: 24,000 payments; medium: 120,000) migrated by the same utility, then legacy vs modern queries compared.

## 9. Story path

```mermaid
flowchart LR
    S0["S0 baseline"] --> S0B["S0B interface,<br/>legacy moved"] --> S1["S1 modern schema,<br/>Flyway, data sources"] --> S2["S2 --migrate"] --> S3["S3 typed service"] --> S3B["S3B parallel run"] --> S4B["S4B benchmark"] --> S5["S5 notes, cleanup"] --> S6["S6 removal doc<br/>(not executed)"]
```

Each story is a `feature/rakhitha/<topic>` branch fast-forwarded into `rakhitha/main`; `main` is untouched.

## 10. Last transition stage: rollback window

After cut-over, the service runs `mode=modern`, but the transition is not over yet:

| Step | State | Rollback available |
|---|---|---|
| 1. Hypercare | `mode=modern`; `migration` and `legacy` code still present | Route or `mode=legacy` restart |
| 2. Migration code removed (cut-over plan 6.1) | `mode=modern`; `legacy` code and `LEGACY` schema still present | `mode=legacy` restart |
| 3. Rollback window ends (cut-over plan 6.3) | Legacy code, legacy data source, `mode` switch and `LEGACY` schema (after archival) removed | Tagged redeploy and archived backups only |

Step 3 reaches the **final architecture** (`03_FINAL_ARCHITECTURE.md`).

