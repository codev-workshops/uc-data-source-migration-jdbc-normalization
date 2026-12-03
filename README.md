# Data Source Migration: Legacy to Modern

A small Spring Boot loan management application that currently connects to a **legacy data warehouse** (simulated via H2 with legacy-style schemas). The workshop challenge is to migrate the data source to a **modern schema** while keeping the application functional.

## Overview

This app manages loan data: borrowers, loan products, loan accounts, and payment history. It currently reads from legacy tables with denormalized structures, cryptic column names, and outdated patterns. The goal is to rewire it to use a normalized modern schema with clear naming conventions.

## Migration status

The migration is implemented (Tasks 1 to 5). The API is served from the **modern** schema by default
(`app.loan-service.mode=modern`); the legacy code stays in the repository, flagged `@Deprecated`, for rollback.
Decisions, limitations, production blockers and how to run each part: **[docs/DATA_SOURCE_MIGRATION_NOTES.md](docs/DATA_SOURCE_MIGRATION_NOTES.md)**.
A plain-language version for non-technical readers: [docs/MIGRATION_NOTES_STAKEHOLDER_SUMMARY.md](docs/MIGRATION_NOTES_STAKEHOLDER_SUMMARY.md).

```
┌──────────────────────────────────────────────┐
│ Loan Service (Spring Boot)                    │
│  Controllers ─► LoanOperations                │
│                  ├─ modern   (default)        │ ─► MODERN schema (Flyway V1, typed, normalized)
│                  ├─ legacy   (rollback)       │ ─► LEGACY schema (unchanged, never written)
│                  └─ migration (parallel run)  │ ─► both, compared on every request
│  --migrate: backup, migrate, check, report    │   LEGACY ─► MODERN
└──────────────────────────────────────────────┘
```

## Legacy schema (source)

The legacy tables:
- `CDW_BORR_MSTR` — Borrower master (denormalized, cryptic columns)
- `CDW_LN_PROD` — Loan products
- `CDW_LN_ACCT` — Loan accounts (wide table with embedded borrower data)
- `CDW_PMT_HIST` — Payment history

See `data/legacy-schema/` for full DDL and `data/mappings/` for column-level mappings.

## Modern schema (target)

The normalized tables:
- `borrowers` — Clean borrower records
- `loan_products` — Product catalog
- `loan_accounts` — Normalized loan accounts with foreign keys
- `payments` — Payment records

See `data/modern-schema/` for target DDL.

## Quick Start

```bash
./mvnw -DskipTests package
java -jar target/loan-service-1.0.0.jar --migrate    # once: backup, LEGACY -> MODERN, checks, report (exit 0 = success)
java -jar target/loan-service-1.0.0.jar              # serves the API from MODERN (default)
java -jar target/loan-service-1.0.0.jar --app.loan-service.mode=legacy   # rollback: the original legacy code path
```

`mode=modern` refuses to start until `--migrate` has filled the `MODERN` schema. The first start on a new database
seeds `LEGACY` once; delete `./data/db/` to start again from an empty database. What `--migrate` does, its reports and
exit codes, and how a new database is seeded after the migration code is removed:
[notes section 14](docs/DATA_SOURCE_MIGRATION_NOTES.md#14-how-to-run). Switching between legacy and modern while the
server runs (parallel run, admin page on `127.0.0.1:8081`): notes section 14.4. `./mvnw verify` runs the full suite;
`./mvnw verify -Pperformance` adds the benchmark.

The app runs on `http://localhost:8080` with endpoints:
- `GET /api/loans` — List all loans
- `GET /api/loans/{id}` — Get loan details
- `GET /api/borrowers` — List borrowers
- `GET /api/borrowers/{id}` — Get borrower with loans
- `GET /api/loans/{loanId}/payments` — Payment history for a loan

## Tech Stack

- Java 17
- Spring Boot 3.2
- Spring Data JPA
- H2 file database `./data/db/loandb` with schemas `LEGACY` (simulated legacy DW) and `MODERN`; delete `./data/db/` to reset. Tests use in-memory databases
- Flyway (manages the `MODERN` schema only)
- Maven

## License

MIT
