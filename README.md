# Data Source Migration: Legacy to Modern

A small Spring Boot loan management application that currently connects to a **legacy data warehouse** (simulated via H2 with legacy-style schemas). The workshop challenge is to migrate the data source to a **modern schema** while keeping the application functional.

## Overview

This app manages loan data: borrowers, loan products, loan accounts, and payment history. It currently reads from legacy tables with denormalized structures, cryptic column names, and outdated patterns. The goal is to rewire it to use a normalized modern schema with clear naming conventions.

## Architecture

```
┌─────────────────────────────┐
│   Loan Service (Spring Boot)│
│                             │
│  Controllers ─► Services    │
│                  │          │
│              Repositories   │
│                  │          │
│         Legacy DataSource   │  ← YOU ARE HERE
│         (H2 / legacy schema)│
│                             │
│         Modern DataSource   │  ← MIGRATE TO HERE
│         (H2 / modern schema)│
└─────────────────────────────┘
```

## Migration Status

The app now reads the modern schema. Legacy `CDW_*` tables are still created and seeded in the same H2 database and are copied into the modern tables at startup by an idempotent migration. See `DATA_SOURCE_MIGRATION_NOTES.md` for details.

## Legacy Source

The legacy tables:
- `CDW_BORR_MSTR` — Borrower master (denormalized, cryptic columns)
- `CDW_LN_PROD` — Loan products
- `CDW_LN_ACCT` — Loan accounts (wide table with embedded borrower data)
- `CDW_PMT_HIST` — Payment history

See `data/legacy-schema/` for full DDL and `data/mappings/` for column-level mappings.

## Modern Schema

Normalized tables read by the application:
- `borrowers` — Clean borrower records
- `loan_products` — Product catalog
- `loan_accounts` — Normalized loan accounts with foreign keys
- `payments` — Payment records

See `src/main/resources/schema-modern.sql` for the DDL the app loads (based on `data/modern-schema/`, plus `payments.external_id`).

## Quick Start

```bash
./mvnw spring-boot:run   # run the app
./mvnw test              # run the test suite
```

The app runs on `http://localhost:8080` with endpoints:
- `GET /api/loans` — List all loans
- `GET /api/loans/{id}` — Get loan details
- `GET /api/borrowers` — List borrowers
- `GET /api/borrowers/{id}` — Get borrower with loans
- `GET /api/loans/{loanId}/payments` — Payment history for a loan

### Dual-read mode

A runtime flag chooses which schema serves the API: `modern` (default), `legacy`, or `shadow` (serves legacy, also reads modern and records any difference).

```bash
curl localhost:8080/admin/read-mode                       # current mode + shadow stats
curl -X PUT 'localhost:8080/admin/read-mode?mode=shadow'  # switch without restart
curl -X DELETE localhost:8080/admin/read-mode/shadow-stats
```

Set the startup mode with `loanservice.read-mode`. The admin endpoint has no authentication and is controlled by `loanservice.read-mode.admin-enabled`. See `DATA_SOURCE_MIGRATION_NOTES.md`.

### Reconciliation queries

`src/main/resources/reconciliation/reconciliation.sql` compares legacy and modern data (row counts, every column, money totals, foreign keys, payment-total rules). Paste it into the H2 console at `/h2-console` (JDBC URL `jdbc:h2:mem:legacydw`, user `sa`). `CHECK` blocks return no rows when the data matches.

### Performance benchmark

`./mvnw test -Dtest=SchemaQueryBenchmark -Dbenchmark=true` times 8 equivalent queries on the legacy VARCHAR schema, the legacy schema with indexes added, and the typed modern schema, at 1k/10k/100k payments. Results go to `target/benchmark-results.md`. The findings are in `DATA_SOURCE_MIGRATION_NOTES.md`.

## Tech Stack

- Java 17
- Spring Boot 3.2
- Spring Data JPA
- H2 (in-memory; one database holding the legacy and modern schemas)
- Maven

## License

MIT
