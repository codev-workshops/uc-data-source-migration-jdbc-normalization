# Loan Service: Final Architecture (Modern)

**Status:** target design, approved through the migration proposal. Not implemented yet.
**State:** the fully cleaned-up end state. It assumes all migration code has been removed: the `migration` package (utility, parallel run, admin), the `legacy` package and its SQL, the `LEGACY` schema and the `mode` switch (cut-over plan, phase 6). The removal is **documented only** in this exercise; in the repository the code is kept.


> **Not done in this exercise:** no clean-up is performed. The `migration` package, the `legacy` code, the `LEGACY` schema, reports, logs and backups all stay in the repository. The exercise ends in the transition state with `app.loan-service.mode=modern` set. The final state below is the documented target, reached only through the production cut-over plan (`06_PRODUCTION_CUTOVER_PLAN.md`, phase 6).

---

## 1. Overview

The service reads a typed, normalized schema. No parsing happens on the request path. The API is identical to today, except the two approved differences ID1 and ID2.

```mermaid
flowchart LR
    Client["API client"] -->|"HTTP JSON (same contract)"| LC["LoanController"]
    Client --> BC["BorrowerController"]
    LC --> OPS{{"LoanOperations"}}
    BC --> OPS
    OPS --> LS["service.LoanService<br/>typed entities → DTOs<br/>labels and 'Unknown' at output"]
    LS --> R["repository.* (4)"]
    R --> E["entity.* (4) + enums"]
    E --> DB[("H2 file loandb · MODERN<br/>typed, FKs, CHECKs<br/>versioned by Flyway")]
```

## 2. Technology

| Item | Value |
|---|---|
| Java / framework | Java 17, Spring Boot 3.2.3 (unchanged) |
| Database | One H2 **file** database `./data/db/loandb`, schema `MODERN` only |
| Schema versioning | Flyway (`flyway-core`, managed by Spring Boot), `MODERN` only, `V1__create_modern_tables.sql`, later `V2…`; `clean` disabled |
| Data sources | One (`spring.datasource.*`, `MODERN`); the second, legacy data source is removed |
| Mode switch | Removed: `LoanServiceSelectionConfig` and `app.loan-service.mode` no longer exist; `service.LoanService` is the only implementation |

## 3. Code structure

```
com.workshop.loanservice
├── LoanServiceApplication.java   no --migrate handling
├── controller/   inject LoanOperations (type change only)
├── dto/          unchanged
├── service/      LoanOperations, LoanService (typed; LoanOperations may later be folded into LoanService)
├── entity/       Borrower, LoanProduct, LoanAccount, Payment + BorrowerStatus, LoanStatus, PaymentType, PaymentStatus
├── repository/   BorrowerRepository, LoanProductRepository, LoanAccountRepository, PaymentRepository
└── config/       DataSourceConfig
resources: application.properties, db/migration/V1__create_modern_tables.sql (+ V2…)
```

**Removed (documented, not executed in this exercise):**

| Removed | When (cut-over plan) |
|---|---|
| `migration` package (`utility`, `parallelrun`, `admin`), `src/main/resources/migration/`, migration test folders, port 8081 | Phase 6.1, when the rollback window ends (kept until then for re-migration, notes 17.2) |
| `legacy` package, `schema-legacy.sql`, `data-legacy.sql`, legacy data source, `LoanServiceSelectionConfig`, `app.loan-service.mode`, `LEGACY` schema (after archival) | Phase 6.3, after the rollback window ends |
| Golden-replay tests in `legacy`/`migration` modes | With the code they test; their reports stay archived |

`reconciliation.sql` is archived as `docs/reconciliation.sql`; all evidence is retained.

## 4. Data model (MODERN)

```mermaid
erDiagram
    borrowers ||--o{ loan_accounts : borrower_id
    loan_products ||--o{ loan_accounts : product_id
    loan_accounts ||--o{ payments : loan_account_id
    borrowers {
        BIGINT id PK
        VARCHAR external_id UK
        VARCHAR ssn_hash
        VARCHAR status "CHECK"
    }
    loan_products {
        BIGINT id PK
        VARCHAR code UK
        VARCHAR type
        VARCHAR rate_type "CHECK"
        BOOLEAN is_active
    }
    loan_accounts {
        BIGINT id PK
        VARCHAR account_number UK
        DECIMAL original_amount
        DATE origination_date
        VARCHAR status "CHECK"
        VARCHAR property_type
    }
    payments {
        BIGINT id PK
        VARCHAR payment_id UK
        DATE payment_date
        DECIMAL total_amount
        VARCHAR type "CHECK"
        VARCHAR status "CHECK"
    }
```

| Decision | Final rule |
|---|---|
| Keys | Generated `BIGINT id`; natural legacy keys kept in `UNIQUE` columns |
| Payment IDs | `payment_id` = exact legacy `PMT_SEQ_NBR`; `id` = its number where valid, otherwise generated; identity restarted above the highest ID (DV1, DV2) |
| Types | `DATE`, `DECIMAL`, `INT`, `BOOLEAN` (Java `LocalDate`, `BigDecimal`, `Long`, `Boolean`) |
| Closed code lists | CHECK constraints and Java enums (DV5): borrower status, loan status, payment type, payment status, rate type |
| Open lists | No constraint: product type, property type, employment status |
| Property type | Stores today's API label (DV4); future: store codes and translate in code (KL7) |
| Missing values | Stored as SQL `NULL`; "Unknown" added only in the response |
| SSN | Copied unchanged into `ssn_hash`; re-encryption is a **production blocker** (KL8) |
| Denormalized copies | Dropped (borrower name and SSN last 4 in loans) |

## 5. API contract

Identical to today (R1), with two approved exceptions:
- **ID1:** amounts carry their column scale (`285000.00` instead of `285000`); the value is equal.
- **ID2:** payments sorted by the real date, newest first, ties by payment ID; same items.

Kept on purpose, documented as future improvements: HTTP 500 for unknown IDs (KL3), `200 []` for payments of an unknown loan (KL4).

## 6. Operations

| Area | Final rule |
|---|---|
| Rollback | No code-level legacy fallback. Recovery is a tagged redeploy plus the archived verified backups; this is why the legacy code is removed only after the rollback window ends |
| Schema change | New Flyway version only; applied versions never edited (checksums); `clean` disabled |
| Evidence retention | `docs/test-reports/**`, golden files, backups with manifests, `logs/migration-audit.log` and the `LEGACY` archive are kept with the release |
| Tests | Regression against the approved modern golden files; schema, constraint and repository tests |

## 7. Future improvements (not in scope)

| ID | Improvement |
|---|---|
| KL3 / KL4 | Return 404 for unknown IDs, as an announced, versioned API change |
| KL7 | Store stable codes; translate labels in code (enum or `MessageSource`) for i18n |
| KL9 | Dropped legacy columns (`BORR_REC_TYP`, copied names, `BORR_SSN_LST4`): data owner confirms each drop before production; a mistaken drop is fixed with Flyway `V2` first (must close **before** production migration) |
| KL8 | SSN: keyed hash or managed-key encryption after the key owners confirm the format (must close **before** production migration) |
