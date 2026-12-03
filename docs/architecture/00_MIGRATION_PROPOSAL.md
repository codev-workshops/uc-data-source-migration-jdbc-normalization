# Loan Service: Legacy to Modern Data Source Migration
## Architecture and Implementation Proposal

| | |
|---|---|
| Status | **Draft for architectural review.** No application code has been written. |
| Baseline | Branch `rakhitha/main` @ `73ba8b8` (upstream `main` + the build fixes in `docs/CHANGELOG.md`) |
| Scope | Tasks 1 to 5 from `docs/MIGRATION_TASKS.md`, plus a plan for the bonus tasks |
| Author role | Senior Software Developer |

---

## 1. Summary

The goal is to move the loan service from the legacy CDW tables to the normalized modern schema without changing any API response.

The proposal has six parts:

1. **Freeze today's behaviour first (story S0).** Before any production code changes, record every API response (status, content type and exact payload) as golden files, and save a baseline test report.
2. **Add the modern side next to the legacy side.** That means a second H2 data source, typed JPA entities and Spring Data repositories, all on the stack the project already uses: Spring Boot 3.2, Spring Data JPA and H2.
3. **Migrate the data with a Spring service** that reads the legacy tables, converts the values with small rules that are unit-tested, links rows by foreign key, writes the modern tables, and reports any rejected rows and reconciliation results.
4. **Back up before anything runs.** A verified H2 backup is taken before the baseline and before every migration run. Restore is available at three levels: transaction, data and application (section 4.7).
5. **Put an interface in front of the service; keep the original untouched.** The controllers depend on a new `LoanOperations` interface. The original `LoanService` stays unchanged as the legacy implementation. `service.LoanService` reads the new repositories. `MigrationLoanService` follows one `MigrationRoute` enum (`LEGACY_ONLY`, `MODERN_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`) to run either side or both, compare results and measure performance. The route can be changed at runtime in migration mode. The property `app.loan-service.mode` picks the implementation at startup (section 4.8). **Naming (ADR-18):** the original classes move unchanged into a `legacy` package, so the original becomes `legacy.service.LoanService` and the new implementation takes the plain name `service.LoanService`. In this document a bare `LoanService` means the original.
6. **After every story, compare all responses with the baseline,** produce a before/after report including payloads, and commit it. A response that differs fails the build unless the difference is listed and justified.

Everything else in this document explains the design and the decisions behind it.

---

## 1A. Binding Rules

Every design decision, story and review in this document must follow these rules. A change that would break one of them is not allowed. It has to be escalated for an explicit decision.

| Rule | Statement | What it covers | How it is enforced |
|---|---|---|---|
| **R1: The API contract must not change** | Every endpoint keeps the same request, response and error behaviour before, during and after the migration. **The only exceptions are the owner-approved intentional differences in section 9B (ID1 decimal places, ID2 payment order)**, each with a narrow rule in `allowed-differences.json` | Endpoint paths and HTTP methods; status codes, including today's 500 for unknown IDs and 200 `[]` for an unknown loan's payments; `Content-Type`; JSON field names, nesting, types and `null` handling (for example `"loans":null` in borrower lists); values and their formatting (`MM/dd/yyyy` dates, code labels, name and address composition); list order; the shape of error bodies | S0 golden files, recorded once and never re-recorded (ADR-11); the API regression harness run at every story and in every mode (section 7.3); the parallel-run comparison in migration mode (section 4.8). Controllers and DTOs are not changed, apart from the injected type in S0B |
| **R2: Legacy logic must not change; the plumbing around it may** | The legacy business logic keeps running exactly as it does today, as the reference and as the rollback target. Supporting changes **around** it are allowed when the migration needs them or they improve the architecture, as long as the legacy path still matches the golden files on the final code | **Frozen (no logic edits; moved to `legacy.*` in S0B):** `LoanService` (its conversion helpers, lookups and error throwing); the `Legacy*` entities and repositories; `schema-legacy.sql` and `data-legacy.sql`. The legacy data is only read, never written. **Plumbing (may change, must stay transparent):** the `LoanOperations` interface, `LegacyLoanServiceAdapter`, the injected type in the controllers, and the data source, EntityManagerFactory and transaction manager configuration | **1. Frozen files:** `LegacyCodeIntegrityTest` compares each frozen file with its `main` version after removing **only** the `package` and `import` lines and `@Deprecated`; everything else must be identical (SHA-256 of the normalized text, manifest recorded from `main` in S0). **2. Legacy path on the final code:** the golden regression runs in `mode=legacy` in every story and **again on the final code in S4 and S5**, after all plumbing is in, so it proves the plumbing broke nothing. **3. Supporting checks (cheap, kept):** `LegacyAdapterDelegationTest` (pure pass-through) and `LegacyPathWiringTest` (adapter, the one `LoanService`, the legacy data source on the `LEGACY` schema). **Data:** read-only legacy transactions. The only planned changes to frozen files are the move into `legacy.*` in S0B and `@Deprecated` in S5. Neither changes logic, and the normalized comparison ignores exactly those lines |
| **R3: Go-live requires zero discrepancy logs** | Cutover to modern (S3B stage 3 onward, and `mode=modern`) is allowed only if the tests pass with **zero `MIGRATION_DISCREPANCY` error logs** | Every legacy vs modern difference that `MigrationLoanService` finds, **except the approved ID1 and ID2 differences** (section 9B), which are counted separately as `approvedDifferences` and logged at `INFO`. That covers: a different value, field, type, order or `null`, and a different outcome (one side throws, or the two throw different exceptions) | `DiscrepancyGateIT` runs the full golden regression in `mode=migration` with `BOTH_RETURN_LEGACY` and `BOTH_RETURN_MODERN`. It forces `discrepancy-check.enabled=true`, captures the logger with Logback's `ListAppender` (already on the classpath), and fails on any event. During a manual parallel run, `grep -c MIGRATION_DISCREPANCY logs/loan-service.log` must be 0 and the `mismatches` and `errors` metrics must be 0. Turning the checks off (for example in the `perf` profile) never makes the gate pass, because the gate test turns them on itself |
| **R4: Go-live requires a flawless migration on the data being migrated** | No go-live until a `--migrate` run on the data that will actually be migrated finishes with **no errors**. A clean run on the provided seed data certifies the migration **only for that data**. For production, the same gate must be met on production data: first on rehearsal copies, then on the real cut-over run | "No errors" means exit code 0, zero `REJECTED`, `CHILD_OF_REJECTED` and `DUPLICATE_SKIPPED` lines, all of I1 to I11 and DQ1 passing, and every other change-log line (`ID_GENERATED`, `BLANK_TO_NULL`, `TRIMMED`, `KEPT_AS_STORED`) reviewed and accepted. On the seed data there must be no change-log lines at all apart from the summary counts | `CleanMigrationGateIT` (S2) runs `--migrate` on the unmodified seed data and fails on any of the above. For production, the documented rehearsal procedure (S6, step 0) must be followed, with its evidence archived. Any error in the real cut-over run means restore from the backup and no go-live. Open production blockers (KL8 SSN encryption; KL9 dropped data that cannot be recreated) must be closed before the first production rehearsal Rejection policy (approved by Rakhitha): a rejected **non-operational** record is acceptable only with an approved reason category: `DUPLICATE` (a copy of a migrated record), `INCOMPLETE_INACTIVE` (incomplete, and the customer no longer exists), or `OBSOLETE` (too old, or too corrupt to correct or make sense of). Each is listed by key, category and approver in the report and change log; its records then no longer appear in the API, which is documented. Any rejected **operational** record blocks go-live: a loan with status `ACT`, `DFT` or `FRB`, its borrower and product, and its payments. **All test data must migrate with zero rejections** (approved by Rakhitha): the seed data, the generated performance data (S4B) and every test fixture. The only exception is a test that plants a bad row on purpose to prove it is rejected; such a test asserts exactly the planted rejections and no others |

**Why R2 allows plumbing changes, and how they are verified.** Running two data sources side by side and choosing an implementation at startup can't be done without some plumbing: the interface, the adapter, and our own data source and transaction configuration. The interface also improves the design, because controllers depend on an abstraction rather than a concrete class. So R2 freezes the **logic**, not the wiring, and proves the wiring by results:
1. **The logic is unchanged:** the frozen files are identical to `main` apart from their `package` and `import` lines and `@Deprecated` (normalized hash test).
2. **The plumbing is transparent:** the golden files are replayed against the legacy path (`mode=legacy`) after every story, and **on the final code**. If any plumbing change altered legacy behaviour, a golden case fails.

**Coverage: today's data vs future data.**

| Concern | Today's data (seed) | Future data (anything not in the seed) |
|---|---|---|
| Legacy path still behaves the same | Golden regression in `mode=legacy` on the final code | — (legacy logic is frozen, so it behaves as before on any data) |
| Modern gives the same answers as legacy | Golden regression in `migration` and `modern` modes | `MigrationLoanService` in a `BOTH_*` route compares every live request at DTO level (section 4.8) |
| Differences are visible and block go-live | `DiscrepancyGateIT` (R3) | `MIGRATION_DISCREPANCY` error logs and the `mismatches` metric during the parallel run (R3) |
| Migration is flawless (R4) | `CleanMigrationGateIT` on the seed data | Rehearsal `--migrate` runs on copies of production data, repeated until clean, then a clean real cut-over run (S6, step 0) |
| Data integrity after migration | Migration validation against the expected-data file | Integrity checks I1 to I11 and DQ1 on demand from the admin page, and the generated benchmark data (S4B) |

The golden files only cover the seed data. The parallel run in migration mode re-checks the result on whatever data arrives later, so the protection keeps working after the tests have run.

**What R1 means for the planned differences.** Section 9 reviews every candidate difference against R1. Each one is resolved by the design or blocked by a cutover gate, so **no contract difference is planned**. An exception would need the owner's explicit approval.

---

## 1B. Assumptions

Assumptions are decisions the task text leaves open. Each one quotes its evidence and says how to reverse it. S5 copies this section word for word into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Assumptions".

### AS1: legacy and modern live in one database, in two schemas, reached through two data sources

**Assumption.** The legacy tables and the modern tables are in **one H2 database (`loandb`)**, in separate schemas `LEGACY` and `MODERN`. The application reaches them through **two Spring data sources**, one per schema.

**What the task text says** (`docs/MIGRATION_TASKS.md`, quoted exactly):

| Where | Text | What it implies |
|---|---|---|
| Task 1, objective | "configure a second data source" | Two **data sources** are required. A second **database** is not mentioned anywhere |
| Task 2, title and objective | "Write Data Migration Script"; "a migration utility that reads from legacy tables and writes to modern tables" | A script that reads one side and writes the other |
| Task 2, step 2 | "Write a migration service/script" | A script is a valid form |
| Bonus | "Write SQL queries that compare legacy vs. modern data for reconciliation" | One SQL query must read both sides |
| Task 4 and bonus | "Both data sources produce the same business-meaningful results"; "switch between legacy and modern data sources at runtime" | Again data sources, not databases |

**Reasoning.**
1. A Spring data source is a connection setup. Two data sources can point at one database, so Task 1 is met either way.
2. Two task items only work as plain SQL if both sides are in the same database: the migration "script" and the comparison queries. Standard SQL can't join tables in two separate H2 in-memory databases. Only H2's own `CREATE LINKED TABLE` can, and the task never mentions it.
3. So the reading that makes every task item possible with plain SQL is one database with two schemas. We assume that was the intent.
4. The repository name ("jdbc-normalization") and the README ("simulated via H2") also point to a single simulated environment, not a separate production server for each side.

**Alternatives considered.**

| Option | Task 1 ("second data source") | SQL comparison (bonus) | Why not chosen |
|---|---|---|---|
| Two separate databases | Met | Only with H2 `CREATE LINKED TABLE` | H2-specific, more setup, and the task doesn't hint at it |
| One database, one data source | **Not met** | Plain joins | Fails Task 1 |
| **One database, two schemas, two data sources (chosen)** | Met | Plain cross-schema joins | — |

**Consequences** (section 4.3):
- Two data sources, each with its own connection pool, `EntityManagerFactory`, transaction manager, entity packages and `hibernate.default_schema`.
- The legacy SQL files stay unchanged: the `LEGACY` data source sets its schema in the URL, so the unprefixed table names land in `LEGACY`.
- Cross-schema SQL appears only in `sql/reconciliation.sql` and `docs/reconciliation-compare.sql`. The services and controllers never use it.
- Legacy is never written:
  - read-only transactions;
  - backups and restores cover the `MODERN` schema only;
  - integrity check I8 and startup check 3 compare `LEGACY` with the S0 baseline.
- Test contexts share one generated database name across both data sources (section 7.7).

**Limitation.** In a real production migration, the legacy warehouse and the new database are often on different servers. Then the comparison SQL needs a database link (or the Java comparison that `MigrationReconciliation` already supports), and backups are taken per server.

**How to reverse it.** Only configuration and SQL change: point the two URLs at two databases, and replace the cross-schema joins in `reconciliation-compare.sql` with `CREATE LINKED TABLE`. Entities, repositories, services, the migration code and the tests stay the same.

**Status.** Approved by the reviewer (Rakhitha). Recorded as ADR-19.

## 1C. Technology Decisions

Decisions where we add something the project doesn't have today. Each one gives the evidence, the reasoning, the alternatives, the consequences and how to reverse it. S5 copies this section word for word into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Decisions".

### TD1: Flyway versions the `MODERN` schema; the data migration stays a separate Java utility

**Evidence.** The project has no schema-migration tool today: `pom.xml` has only `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `h2` and `spring-boot-starter-test`, and the schema comes from `spring.sql.init` scripts. Nothing in `docs/MIGRATION_TASKS.md` or the README rules out a new tool. Task 1 asks to "Review `data/modern-schema/modern_tables.sql`" and build on the modern schema, but doesn't say how the schema is created.

**Decision.**
- Add `org.flywaydb:flyway-core`, with the version managed by the Spring Boot 3.2.3 parent.
- `src/main/resources/db/migration/V1__create_modern_tables.sql` holds `modern_tables.sql` plus the approved changes (M1 `payment_id` and M3 CHECK constraints, DV5).
- Spring Boot runs Flyway on the `@Primary` data source (`MODERN`) at start-up, **in every mode, including `legacy`**, before Hibernate checks the tables. In `legacy` mode it only creates the empty `MODERN` tables. Settings: `spring.flyway.schemas=MODERN`, `default-schema=MODERN`, `clean-disabled=true`.
- `LEGACY` stays as it is: the unchanged `schema-legacy.sql` and `data-legacy.sql` run through their own initializer while `LEGACY` is empty. Flyway never touches it.
- The data migration stays the Java `--migrate` utility (ADR-09). Flyway changes the schema; the utility moves the data once.

**Reasoning.**
- **This is an architectural modernisation.** After cut-over the modern schema is the system of record and will change. Versioned, checksummed schema changes are the standard way to do that in Spring Boot.
- **Less custom code.** Without Flyway we would write our own "create the tables only while the schema is empty" initializer, which does part of Flyway's job and keeps no version history.
- **Low cost.** One dependency, version-managed by Boot, with H2 support and Boot auto-configuration. No new runtime service.
- **Clear split of jobs.** Schema changes (DDL) are plain SQL in Flyway. The data migration needs Java (parsing, payment ID collisions, backup, change log, integrity checks), so it stays in the utility.

**Alternatives considered.**
| Option | Why not |
|---|---|
| Plain `schema.sql` with a run-once initializer | Custom code; no versioning, so later table changes have no safe path |
| Flyway Java migration that also copies the data | Runs inside server start-up (against ADR-09), and can't produce the backup, report, change log and exit code cleanly |
| Flyway for `LEGACY` too | Changes how legacy is created, which R2 forbids; legacy is frozen and only read |

**Rules that keep Flyway and the utility from conflicting.**
| Risk | Rule |
|---|---|
| A later `V2` changes columns and breaks the utility's inserts | The utility reads `flyway_schema_history` and runs only when the schema version is exactly the one it was written for (`V1`). Otherwise it stops with exit code 1. The data migration happens at cut-over, before any `V2` |
| Someone edits `V1` after it has run | Flyway's checksum check (`validate-on-migrate`, on by default) fails start-up. Applied files are never edited; every change is a new file |
| A restore leaves data and schema version out of step | `flyway_schema_history` lives in `MODERN`, so a `MODERN` backup and restore (section 4.7) carry them together |
| A later migration rebuilds `payments` | It must restart the identity above the highest `id`, as the utility does after migrating |
| `flyway clean` wipes `MODERN` | `spring.flyway.clean-disabled=true` |
| Server and utility start Flyway at the same time | Flyway locks its history table; the second one finds nothing to apply |
| Legacy mode on a never-migrated database | Flyway only creates the empty `MODERN` tables; `mode=legacy` never reads them (`LegacyModeWithoutMigrationTest`) |

**Tests (S1, S2).**
- `FlywaySchemaTest`: on a fresh database, `MODERN` is at version 1, Hibernate `validate` passes, and `LEGACY` has no Flyway history table and is unchanged.
- `SchemaConformanceTest`: `V1` equals `modern_tables.sql` apart from the approved changes.
- `MigrationSchemaVersionTest`: with an extra test-only `V2` applied, `--migrate` refuses to run and exits with 1.
- That Flyway runs before Hibernate's check, with our own factory beans, is confirmed by a test rather than assumed.

**Consequences.** No `schema.sql` is created. `data/modern-schema/modern_tables.sql` stays as the target documentation and is kept equal to `V1`. Later schema changes after cut-over are added as `V2…` files and reviewed like code.

**How to reverse it.** Remove the dependency and the `spring.flyway.*` settings, rename `V1__create_modern_tables.sql` to `schema.sql`, and run it with a modern `DataSourceScriptDatabaseInitializer`. Entities, services and the migration utility (apart from its version check) don't change.

**Status.** Approved by the reviewer (Rakhitha), including running in every mode (open question 14). Recorded as ADR-20.

## 2. Current State (verified)

### 2.1 Repository structure

```
pom.xml                         Spring Boot 3.2.3 parent, Java 17
mvnw, mvnw.cmd, .mvn/           Maven wrapper (Maven 3.9.6)
data/
  legacy-schema/cdw_tables.sql  Notes only (points to schema-legacy.sql)
  modern-schema/modern_tables.sql  Target DDL (not used by the app yet)
  mappings/column_mappings.md   Column-by-column legacy → modern rules
docs/
  MIGRATION_TASKS.md            Workshop tasks
  CHANGELOG.md                  Our change log
src/main/java/com/workshop/loanservice/
  LoanServiceApplication.java
  controller/  LoanController, BorrowerController
  service/     LoanService             (all legacy translation logic)
  dto/         LoanSummaryDto, BorrowerDto, PaymentDto
  entity/      LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
  repository/  Legacy*Repository (Spring Data JPA, String IDs)
src/main/resources/
  application.properties        One H2 in-memory data source "legacydw"
  schema-legacy.sql, data-legacy.sql
src/test/java/.../LoanServiceApplicationTests.java   contextLoads only
```

### 2.2 Configuration
- There is one data source, `jdbc:h2:mem:legacydw;DB_CLOSE_DELAY=-1`, set up by Spring Boot auto-configuration.
- `spring.jpa.hibernate.ddl-auto=none`. The schema and data come from `spring.sql.init.*`, using `schema-legacy.sql` and `data-legacy.sql`.
- `show-sql=true`, and the H2 console is at `/h2-console`. `spring.jpa.open-in-view` is on by default, which Spring logs as a warning.
- Dependencies: `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `h2` and `spring-boot-starter-test`. There is no Lombok, Flyway or Actuator.

### 2.3 Coding conventions we will follow
- Layered packages: `controller`, `service`, `repository`, `entity`, `dto`.
- Constructor injection, with no field `@Autowired`.
- Hand-written getters and setters (no Lombok), and a short Javadoc on each class.
- Repositories are interfaces annotated `@Repository` that extend `JpaRepository`, with derived query methods.
- Java 17 features: `switch` expressions and streams with `Collectors.toList()`.

### 2.4 Exception handling (the existing mechanism)
- The service throws `new RuntimeException("Loan not found: " + id)` and `new RuntimeException("Borrower not found: " + id)`.
- There is no `@ControllerAdvice`. Spring Boot's default `BasicErrorController` turns the exception into **HTTP 500** with the body `{"timestamp","status":500,"error":"Internal Server Error","path"}`. The message is not included, because `server.error.include-message` defaults to `never`.
- An unknown loan on `/api/loans/{id}/payments` returns **200 `[]`**, because there is no lookup.
- **We keep this mechanism unchanged,** as the review rules require. The golden tests will pin these responses down.

### 2.5 Current API contract
I recorded these by running the unmodified app.

| Endpoint | Behaviour today | Notes that matter for the migration |
|---|---|---|
| `GET /api/loans` | 200, 5 loans | Order is the legacy table's scan order (the order rows were inserted), not sorted by key. `borrowerName` comes from the copied name columns in `CDW_LN_ACCT`. |
| `GET /api/loans/{accountNumber}` | 200 or **500** | 500 for an unknown ID (see 2.4). |
| `GET /api/loans/{accountNumber}/payments` | 200, sorted by `PMT_DT` descending | The sort compares MM/DD/YYYY **as text**. An unknown loan gives `[]`. |
| `GET /api/borrowers` | 200, 5 borrowers | `"loans":null` in list items. `fullName` includes the middle initial (`"James R. Mitchell"`). |
| `GET /api/borrowers/{externalId}` | 200 or **500** | Includes `loans[]`. |

Payload details that must survive the migration:
- Dates are strings in `MM/dd/yyyy` format: `originationDate` and `paymentDate`.
- Codes are expanded to labels: `Active`, `Single Family Residence`, `Condominium`, `Townhouse`, `Regular`, `Posted`. A `null` code becomes `"Unknown"`, and an unknown code is passed through unchanged.
- Decimal numbers keep the scale of the legacy string. `"285,000"` serializes as `285000` and `"0.00"` as `0.00`. **This matters**, see ADR-07.
- The `paymentId` is the legacy `PMT_SEQ_NBR` (for example `PMT-2025120003`), and borrower `id` is the legacy `BORR_ID`.

### 2.6 Seed data
There are 5 borrowers, 5 products, 5 loans and 10 payments.
- Every loan has status `ACT`, and the property types used are `SFR` ×3, `CND` and `TWN`.
- All 10 payments are `REG`/`PST`, and all fall in Nov to Dec 2025.
- So the seed data does not exercise most code branches or the text-based date sort. Our tests must add rows for those cases themselves (section 7.6).

---

## 3. Domain Model

### 3.1 Entities and relationships

**Legacy (today):** four tables linked only by plain `String` IDs, with no declared foreign keys.

```mermaid
erDiagram
    LEGACY_BORROWER {
        String borrowerId PK
    }
    LEGACY_LOAN_ACCOUNT {
        String loanAccountNumber PK
        String borrowerId "no FK"
        String borrowerFirstName "copy"
        String borrowerLastName "copy"
        String productCode "no FK"
    }
    LEGACY_LOAN_PRODUCT {
        String productCode PK
    }
    LEGACY_PAYMENT {
        String paymentSequenceNumber PK
        String loanAccountNumber "no FK"
    }
```

**Transition (S1 to S3B):** both models exist side by side in **one H2 database (`loandb`), in two schemas: `LEGACY` and `MODERN`** (assumption AS1, ADR-19). Natural keys link the two (section 3.2).

**Target (modern):**

```mermaid
erDiagram
    BORROWER ||--o{ LOAN_ACCOUNT : "has"
    LOAN_PRODUCT ||--o{ LOAN_ACCOUNT : "is product of"
    LOAN_ACCOUNT ||--o{ PAYMENT : "receives"

    BORROWER {
        Long id PK
        String externalId UK "legacy BORR_ID"
        String firstName
        String lastName
        String middleInitial
        LocalDate dateOfBirth
        Integer creditScore
        BigDecimal annualIncome
        BorrowerStatus status
    }
    LOAN_PRODUCT {
        Long id PK
        String code UK "legacy PROD_CD"
        String name
        String type
        Integer termMonths
        String rateType
        BigDecimal minAmount
        BigDecimal maxAmount
        Boolean active
    }
    LOAN_ACCOUNT {
        Long id PK
        String accountNumber UK "legacy LN_ACCT_NBR"
        Long borrower_id FK
        Long product_id FK
        BigDecimal originalAmount
        BigDecimal currentBalance
        BigDecimal interestRate
        LocalDate originationDate
        LoanStatus status
        String propertyType
    }
    PAYMENT {
        Long id PK
        String paymentId UK "legacy PMT_SEQ_NBR (DV1)"
        Long loan_account_id FK
        LocalDate paymentDate
        BigDecimal totalAmount
        PaymentType type
        PaymentStatus status
    }
```

The diagram shows only the key fields. The entities will map every column in `modern_tables.sql`.

### 3.2 Legacy vs transition vs modern
| Concern | Legacy (`CDW_*`) | Transition (both live) | Modern |
|---|---|---|---|
| Keys | Natural VARCHAR keys | Natural keys are the bridge: `BORR_ID → external_id`, `PROD_CD → code`, `LN_ACCT_NBR → account_number`, `PMT_SEQ_NBR → payment_id` (M1, DV1). The parallel run matches results by them | `BIGINT` auto-increment surrogate key, plus a natural key with `UNIQUE` |
| Types | Everything VARCHAR | Legacy strings are parsed once, by the migration (C1, C2). The legacy service still parses them on every request | `DATE`, `TIMESTAMP`, `DECIMAL(p,s)`, `INTEGER`, `BOOLEAN` |
| Relationships | None declared. `CDW_LN_ACCT` copies borrower name and SSN-last-4 | Resolved by lookup during migration (C8). Copied names checked against the linked borrower (D4) | Foreign keys `loan_accounts → borrowers / loan_products` and `payments → loan_accounts` |
| Codes | `ACT`, `CLO`, `REG`, `PST`… | Expanded by `LegacyCodeMapper` (C3); unknown codes block cutover (D3) | Readable values (`ACTIVE`, `REGULAR`, `POSTED`) |
| Data ownership | Legacy is the system of record | Legacy remains the system of record; modern is a verified copy, written by the migration utility | Modern is the system of record |

### 3.3 JPA mapping decisions
- **Relationships.** Each child has a `@ManyToOne(fetch = LAZY, optional = false)`: `LoanAccount.borrower`, `LoanAccount.product` and `Payment.loanAccount`. Each parent has the matching `@OneToMany(mappedBy = …)`: `Borrower.loanAccounts` and `LoanAccount.payments`. These satisfy Task 1 step 4. Entities are never serialized to JSON (the API returns DTOs), so the two-way links can't cause JSON loops.
- **Enums.** `@Enumerated(EnumType.STRING)` for `BorrowerStatus {ACTIVE, INACTIVE}`, `LoanStatus {ACTIVE, CLOSED, DEFAULT, FORBEARANCE}`, `PaymentType {REGULAR, EXTRA, PARTIAL, PREPAYMENT}` and `PaymentStatus {POSTED, REVERSED, NSF, PENDING}`. The stored names match the values in `column_mappings.md`, and Flyway V1 adds matching CHECK constraints (M3, DV5). The API labels shown today ("Active", "Regular", "Posted", "Non-Sufficient Funds") are looked up from the enum only when the response is built, so the data holds codes, not display text.
- **Plain strings.** `LoanProduct.type` (`FXD`, `ARM`…) and `rateType` stay `String`, exactly as the target DDL defines them. `propertyType` also stays a `String`, see ADR-06.
- **Java types.** `BigDecimal` with `precision`/`scale` matching the DDL, `LocalDate` for `DATE`, `LocalDateTime` for `TIMESTAMP`, `Integer` and `Boolean`.
- **Equality.** `equals`/`hashCode` are based on the natural key (`externalId`, `code` or `accountNumber`), so they stay stable before and after an entity is saved.

### 3.4 Entity model: legacy vs transition vs target

**What changes and what doesn't.**
- The legacy entities are **not edited**. They stay as they are, only get `@Deprecated` in S5, and the migration reads them.
- The target entities are **new classes** in `entity`. The legacy classes move to `legacy.entity` in S0B (ADR-18).
- The tables below compare each legacy entity field by field with the modern entity that replaces it. Column types come from `modern_tables.sql`, and the transformations come from `column_mappings.md`.
- Changes are marked: **T** = type changed, **R** = renamed, **FK** = string reference replaced by an entity relationship, **E** = code expanded into an enum or Boolean, **D** = dropped, **N** = new field.

**Model overview**

| | Legacy (today) | Transition (S1 to S3B) | Target (modern) |
|---|---|---|---|
| Classes | `LegacyBorrower`, `LegacyLoanProduct`, `LegacyLoanAccount`, `LegacyPayment` | Both sets exist, in separate packages and persistence units | `Borrower`, `LoanProduct`, `LoanAccount`, `Payment`, plus enums `BorrowerStatus`, `LoanStatus`, `PaymentType`, `PaymentStatus` |
| Tables | `CDW_BORR_MSTR`, `CDW_LN_PROD`, `CDW_LN_ACCT`, `CDW_PMT_HIST` | Both sets, in one H2 database `loandb`: schema `LEGACY` and schema `MODERN` (AS1) | `borrowers`, `loan_products`, `loan_accounts`, `payments` |
| Primary key | Natural `String` | Natural key copied into the modern `UNIQUE` column and used to match records | `Long id`, `@GeneratedValue(IDENTITY)`, plus the natural key as a `UNIQUE` field |
| Field types | All `String` | Legacy `String` → typed, through `LegacyValueParser` | `BigDecimal`, `LocalDate`, `LocalDateTime`, `Integer`, `Boolean`, enums, `String` |
| Relationships | None; plain `String` IDs and copied borrower data | Resolved by lookup in parent-first order; orphans rejected | `@ManyToOne` `LoanAccount → Borrower / LoanProduct`, `Payment → LoanAccount`, with the inverse `@OneToMany` |
| Codes | Abbreviated (`ACT`, `REG`, `PST`, `SFR`) | Expanded by `LegacyCodeMapper` | Enum names, a Boolean (`active`) or a label (`propertyType`, ADR-06) |
| Write access | Read and written by the seed scripts | Legacy **read-only**; modern written only by the migration | Modern; legacy is only the migration source |

*Legacy: four tables with no declared relationships (diagram in section 3.1).*

**Borrower:** `LegacyBorrower` (`CDW_BORR_MSTR`) → `Borrower` (`borrowers`)

| Legacy field : type | Modern (target) field : type | Change |
|---|---|---|
| `borrowerId : String` (PK) | `id : Long` (PK, generated) + `externalId : String` (unique) | N, R |
| `firstName`, `lastName`, `middleInitial : String` | same | — |
| `ssnEncrypted : String` | `ssnHash : String` | R |
| `dateOfBirth : String` "MM/DD/YYYY" | `dateOfBirth : LocalDate` | T |
| `addressLine1`, `addressLine2`, `city`, `zipCode`, `email`, `employmentStatus : String` | same | — |
| `stateCode : String` | `state : String` | R |
| `phoneNumber : String` | `phone : String` | R |
| `creditScore : String` | `creditScore : Integer` | T |
| `annualIncome : String` "92,500.00" | `annualIncome : BigDecimal(12,2)` | T |
| `statusCode : String` (`ACT`/`INA`) | `status : BorrowerStatus` (`ACTIVE`/`INACTIVE`) | E |
| `createdDate`, `updatedDate : String` | `createdAt`, `updatedAt : LocalDateTime` | T, R |
| `recordType : String` | — | D |
| — | `loanAccounts : List<LoanAccount>` (`@OneToMany(mappedBy="borrower")`) | N, FK |

**Loan product:** `LegacyLoanProduct` (`CDW_LN_PROD`) → `LoanProduct` (`loan_products`)

| Legacy field : type | Modern (target) field : type | Change |
|---|---|---|
| `productCode : String` (PK) | `id : Long` (PK) + `code : String` (unique) | N, R |
| `description : String` | `name : String` | R |
| `typeCode : String` | `type : String` | R |
| `termMonths : String` | `termMonths : Integer` | T |
| `rateType : String` | same | — |
| `minAmount`, `maxAmount : String` | `minAmount`, `maxAmount : BigDecimal(12,2)` | T |
| `statusCode : String` (`ACT`/`INA`) | `active : Boolean` (`is_active`) | E, R |
| `effectiveDate`, `expirationDate : String` | `effectiveDate`, `expirationDate : LocalDate` | T |
| — | `loanAccounts : List<LoanAccount>` (optional inverse side; leave out unless needed) | N |

**Loan account:** `LegacyLoanAccount` (`CDW_LN_ACCT`) → `LoanAccount` (`loan_accounts`)

| Legacy field : type | Modern (target) field : type | Change |
|---|---|---|
| `loanAccountNumber : String` (PK) | `id : Long` (PK) + `accountNumber : String` (unique) | N, R |
| `borrowerId : String` | `borrower : Borrower` (`@ManyToOne`, `borrower_id`) | FK |
| `borrowerFirstName`, `borrowerLastName`, `borrowerSsnLast4 : String` | — (read from `borrower`) | D |
| `productCode : String` | `product : LoanProduct` (`@ManyToOne`, `product_id`) | FK |
| `originalAmount`, `currentBalance`, `appraisedValue : String` | `BigDecimal(12,2)` | T |
| `monthlyPayment`, `escrowBalance : String` | `BigDecimal(10,2)` | T |
| `interestRate : String` | `interestRate : BigDecimal(5,3)` | T |
| `ltvPercent : String` | `ltvPercent : BigDecimal(5,2)` | T |
| `termMonths`, `delinquencyDays : String` | `Integer` | T |
| `originationDate`, `maturityDate`, `firstPaymentDate`, `nextPaymentDate : String` | `LocalDate` | T |
| `statusCode : String` (`ACT`/`CLO`/`DFT`/`FRB`) | `status : LoanStatus` | E |
| `propertyAddress`, `propertyCity`, `propertyState`, `propertyZip : String` | same | — |
| `propertyType : String` (`SFR`…) | `propertyType : String` (label, ADR-06) | E |
| `createdDate`, `updatedDate : String` | `createdAt`, `updatedAt : LocalDateTime` | T, R |
| — | `payments : List<Payment>` (`@OneToMany(mappedBy="loanAccount")`) | N, FK |

**Payment:** `LegacyPayment` (`CDW_PMT_HIST`) → `Payment` (`payments`)

| Legacy field : type | Modern (target) field : type | Change |
|---|---|---|
| `paymentSequenceNumber : String` (PK) | `id : Long` (PK; the number from `PMT_SEQ_NBR` where possible, otherwise generated: DV2) + `paymentId : String` (unique, **DV1: column added to the target DDL**) | N, R |
| `loanAccountNumber : String` | `loanAccount : LoanAccount` (`@ManyToOne`, `loan_account_id`) | FK |
| `paymentDate`, `receivedDate`, `processedDate : String` | `LocalDate` | T |
| `totalAmount`, `principalAmount`, `interestAmount`, `escrowAmount`, `lateFee : String` | `BigDecimal(10,2)` | T |
| `typeCode : String` (`REG`/`EXT`/`PRT`/`PRE`) | `type : PaymentType` | E, R |
| `statusCode : String` (`PST`/`REV`/`NSF`/`PND`) | `status : PaymentStatus` | E, R |
| `createdDate`, `updatedDate : String` | `createdAt`, `updatedAt : LocalDateTime` | T, R |

**Departures from the target specification:** M1 to M3, see section 3.5.

There are no other changes to tables, columns or types. DTOs (`LoanSummaryDto`, `BorrowerDto`, `PaymentDto`) are **not changed**.

### 3.5 Conformance with the source specifications

The two source documents define the target. The plan follows them **column by column**:
- `data/modern-schema/modern_tables.sql`: DDL, constraints, defaults and indexes.
- `data/mappings/column_mappings.md`: the transformation for each column.

**Coverage**

| Legacy table (columns) | Mapping-doc rows | Modern table (columns) | Mapped | Dropped | Generated | Gap |
|---|---|---|---|---|---|---|
| `CDW_BORR_MSTR` (20) | 20 | `borrowers` (20) | 19 | 1 (`BORR_REC_TYP`) | `id` | — |
| `CDW_LN_PROD` (10) | 10 | `loan_products` (11) | 10 | 0 | `id` | — |
| `CDW_LN_ACCT` (27) | 27 | `loan_accounts` (25) | 24 | 3 (copied borrower name and SSN-last-4) | `id` | — |
| `CDW_PMT_HIST` (14) | 14 | `payments` (14) | 13 | 0 | `id` | `PMT_SEQ_NBR` has no target column, but the API shows it: **M1** |

Every legacy column is either mapped or dropped as the document says. None of the dropped columns is shown by the API: the DTOs have no SSN, record type or copied name fields.

**Rules taken from the specifications and how the plan applies them**

| # | Source | What it says | How the plan applies it | Checked by |
|---|---|---|---|---|
| C1 | Mapping: common patterns 1 and 2 | Parse `MM/DD/YYYY` into `DATE` / `TIMESTAMP`; remove commas and parse into `DECIMAL` | `LegacyValueParser` (strict `MM/dd/uuuu`). A value that doesn't fit the column's precision and scale is rejected | Parser unit tests, expected-rows file |
| C2 | Mapping: `*_CRET_DT`, `*_UPDT_DT` into `TIMESTAMP` | A date-only string becomes a timestamp | Start of day (`00:00:00`), no time zone conversion. `updated_at` keeps the legacy value; there is no `@UpdateTimestamp` during migration | Expected-rows file |
| C3 | Mapping: status expansions | `ACT→ACTIVE`, `INA→INACTIVE`; `ACT/CLO/DFT/FRB`; `REG/EXT/PRT/PRE`; `PST/REV/NSF/PND`; product `ACT→true`, `INA→false` | `LegacyCodeMapper` holds exactly these tables. Any other code is rejected (cutover gate D3) | Mapper unit tests (every code) |
| C4 | Mapping: "Direct copy" for `PROD_TYP_CD`, `PROD_RT_TYP` | Not expanded | `LoanProduct.type` and `rateType` are plain `String` (section 3.3). `rate_type` gets a CHECK constraint (`FIXED`, `VARIABLE`; DV5), and the migration rejects any other value before insert; `type` stays unconstrained because the legacy comment says "etc." | Expected-rows file |
| C5 | Mapping: `PROP_TYP_CD` "SFR→Single Family, CND→Condominium, **etc.**" | Incomplete: `TWN` and `MFR` aren't defined | **M2 / ADR-06** decides the stored label | Approved (DV4) |
| C6 | Mapping: `PMT_SEQ_NBR → id` "legacy ID stored if needed" | The document allows keeping the legacy ID | **M1 / ADR-05 / DV1, DV2**: `payments.payment_id` keeps the value; `id` takes its number where possible | Schema conformance test |
| C7 | Mapping: `BORR_SSN_ENCR` "Direct copy (re-encrypt recommended)" | Re-encryption is recommended, but the repo has no algorithm, key or format information | Copied **unchanged** into `ssn_hash`, so this PII is never lost (approved by Rakhitha). Re-encryption is not possible with what we have; it is **production blocker KL8**, to be closed before any production migration (R4) | Approved (KL8) |
| C8 | Mapping: pattern 5, ID resolution | Look up `borrowers.id` by `external_id`, `loan_products.id` by `code`, `loan_accounts.id` by `account_number` | Lookup maps in parent-first order; a reference that can't be resolved means an orphan, which is rejected (section 4.4) | Migration tests |
| C9 | DDL: `NOT NULL` columns | For example `original_amount`, `origination_date`, `payments.type`, `payments.status`, `loan_products.rate_type` | A blank legacy value for a `NOT NULL` column rejects the row (gate D3). It is never replaced with a default | Edge-case tests (7.6) |
| C10 | DDL: `DEFAULT` values | `status 'ACTIVE'`, `delinquency_days 0`, `escrow_balance 0`, `late_fee 0`, `is_active TRUE`, `created_at/updated_at CURRENT_TIMESTAMP` | The migration **writes every column explicitly** and doesn't rely on defaults. A blank optional value stays `null`, so the API shows the same `null` as legacy (R1). Defaults only apply to rows inserted later, outside the migration | Expected-rows file, R1 goldens |
| C11 | DDL: `VARCHAR(n)` lengths and `UNIQUE` | For example `status VARCHAR(10)`, `external_id UNIQUE` | A value that is too long, or a duplicate natural key, rejects the row with a reason, so the batch never fails on a constraint | Edge-case tests |
| C12 | DDL: 3 foreign keys | `loan_accounts → borrowers / loan_products`, `payments → loan_accounts` | `@ManyToOne(optional = false)` with `@JoinColumn` on the same columns | Hibernate `validate`, conformance test |
| C13 | DDL: 6 indexes | `idx_borrowers_email`, `idx_borrowers_status`, `idx_loan_accounts_borrower`, `idx_loan_accounts_status`, `idx_payments_loan`, `idx_payments_date` | Copied into Flyway `db/migration/V1__create_modern_tables.sql` unchanged. `idx_payments_date` serves the payment sort by real date (ID2) | Conformance test (`INFORMATION_SCHEMA.INDEXES`) |
| C14 | DDL header: "Enum-like status fields with **CHECK constraints**" | The header promises CHECK constraints, but the DDL defines **none** | **M3** adds them in Flyway V1 on the 5 closed value lists (DV5) | Approved (DV5) |
| C15 | Mapping: text the API returns (found by the S4B benchmark) | The strict rules trimmed text and turned blanks into `NULL`. Legacy returns `''` and padded text exactly as stored, so the API changed: `email` and `employmentStatus` from `""` to `null`, a blank `propertyType` from `""` to `"Unknown"`. The seed data has no such values, so S0 to S4 could not see it | **Kept exactly as stored** (approved by Rakhitha, option A): no trim and no blank-to-`NULL` for `BORR_FST_NM`, `BORR_LST_NM`, `BORR_MID_INIT`, `BORR_CTY_NM`, `BORR_ST_CD`, `BORR_PH_NBR`, `BORR_EMAIL_ADDR`, `BORR_EMP_STAT`, `PROD_DESC_TXT`, `PROP_ADDR_LN1`, `PROP_CTY_NM`, `PROP_ST_CD`, `PROP_ZIP_CD`; a blank `PROP_TYP_CD` is stored as it is and every other value is still mapped (C5). Each blank or padded value gets a `KEPT_AS_STORED` change-log line so it can be reviewed and cleaned at source. D4 now compares the copied names exactly, so a padded master name stops the run. Columns the API does not return keep the C1 trim and blank-to-`NULL` rules | `NullableFieldContractIT` (S4B): every nullable legacy column, in turn, set to `NULL`, `''`, whitespace and (API text) padded text on every row; migrated; then all endpoints called on the legacy and the modern service and compared. Only ID1/ID2 may differ; a `NOT NULL` column must give exactly its `MISSING_REQUIRED` rejections and a KL9/D4 column must stop the run |
| C16 | Mapping: natural keys and the references to them (Devin Review on S5) | The strict rules trimmed `BORR_ID`, `PROD_CD`, `LN_ACCT_NBR` and `PMT_SEQ_NBR` (logged `TRIMMED`), and treated keys that differ only by padding as duplicates. Legacy looks records up and joins them by the exact stored value, so a padded ID would answer differently in `mode=modern` | **Kept exactly as stored** (approved by Rakhitha, option B): keys and the references to them (`CDW_LN_ACCT.BORR_ID`, `CDW_LN_ACCT.PROD_CD`, `CDW_PMT_HIST.LN_ACCT_NBR`) are not trimmed; a padded value gets a `KEPT_AS_STORED` line. A padded key is its own record, as in legacy, not a duplicate. A reference that only matches its parent after trimming is an orphan and stops the run. A padded `PMT_SEQ_NBR` cannot derive its `id`, so it gets a logged `ID_GENERATED` | `NullableFieldContractIT` (S5): pads each table's keys with their references, migrates, and compares every endpoint on legacy and modern for the padded and the trimmed ID; padding only a reference must give exactly its `ORPHAN_*` rejections. `MigrationEdgeCaseIT`: `' B-10001'` migrates next to `B-10001` |

**Departures from the specifications (all need approval)**

| # | Specification | Proposed | Why |
|---|---|---|---|
| M1 | `payments` has no column for `PMT_SEQ_NBR` ("legacy ID stored if needed") | Add `payment_id VARCHAR(20) UNIQUE NOT NULL`; derive `id` from it where possible | R1: `paymentId` stays the same (ADR-05). **Approved**; recorded as DV1 and DV2 (section 9C) |
| M2 | `property_type`: "SFR→Single Family, CND→Condominium, etc." | Store the API labels (ADR-06) | R1 with no second mapping; the document's list is incomplete |
| M3 | Header promises CHECK constraints; the DDL has none | Add `CHECK (… IN (…))` on `borrowers.status`, `loan_accounts.status`, `payments.type`, `payments.status` and `loan_products.rate_type`, with exactly the values in section 9C (DV5). No constraint on `loan_products.type`, `loan_accounts.property_type` or `borrowers.employment_status` | Matches what the specification says it intends; a database-level safety net next to the enums. Approved (DV5) |

**Guard tests that keep the plan and the specifications in step**
- **`SchemaConformanceTest` (S1):** compares Flyway `db/migration/V1__create_modern_tables.sql` with `data/modern-schema/modern_tables.sql`. After normalizing whitespace, they may differ only in the approved M1 and M3 changes. It also checks the tables, columns, foreign keys and the 6 indexes in `INFORMATION_SCHEMA`.
- **`MappingCoverageTest` (S2):** reads the four tables in `column_mappings.md`. Each mapped modern column must have a value for every row in `expected-modern-rows.json`. Each dropped column must be missing from the modern entity. So if a column is added to the document, the test fails until the plan covers it.

---

## 4. Proposed Architecture

### 4.0 Legacy vs transition vs proposed architecture

The migration goes through **three states**. Each area the workshop changes is shown in all three:
- **Legacy:** the system today, the S0 baseline.
- **Transition:** S0B to S3B. Both data sources run side by side. The service mode moves from `legacy` to `migration` (parallel run) as the stories land.
- **Proposed:** after S5, `mode=modern`.

Areas the workshop doesn't change are shown once, at the end of the table.

**Overall shape**

```mermaid
flowchart LR
    subgraph CUR["LEGACY (today)"]
        C1[Controllers] --> C2["LoanService<br/>(parses strings, expands codes)"] --> C3["Legacy* repositories"] --> C4[("H2 legacydw<br/>VARCHAR-only CDW_* tables")]
    end
    subgraph TRN["TRANSITION (S0B to S3B, mode=migration)"]
        X1["Controllers<br/>(inject LoanOperations)"] --> X2{{"MigrationLoanService<br/>route enum, compare, time"}}
        X2 --> X3["LoanService<br/>(UNCHANGED)"] --> X4["Legacy* repositories"] --> X5[("H2 loandb · LEGACY schema<br/>read-only")]
        X2 --> X6["service.LoanService"] --> X7["modern repositories"] --> X8[("H2 loandb · MODERN schema")]
        X9["--migrate utility (separate process):<br/>backup, migrate, check"] -.-> X5
        X9 -.-> X8
    end
    subgraph TGT["PROPOSED (after S5, mode=modern)"]
        T1["Controllers<br/>(inject LoanOperations)"] --> T2["service.LoanService"] --> T3["modern repositories"] --> T4[("H2 loandb · MODERN schema<br/>typed, normalized")]
        T5["legacy.* @Deprecated<br/>(mode=legacy rollback until retired)"] -.-> T7[("H2 loandb · LEGACY schema<br/>unchanged")]
    end
```

| Area | Legacy (today) | Transition (S0B to S3B) | Proposed (after S5) | Task / story |
|---|---|---|---|---|
| **Data sources** | One H2 data source (`legacydw`), set up by Spring Boot auto-configuration from `spring.datasource.*` | Two data sources on one H2 database `loandb`: `legacy` (schema `LEGACY`) and `modern` (`@Primary`, schema `MODERN`). Each has its own configuration class, EntityManagerFactory and transaction manager (section 4.3). Legacy is only read | Same two data sources. Legacy is used only as the source for the startup migration | Task 1 / S1.2 |
| **Schema initialization** | `spring.sql.init.*` runs `schema-legacy.sql` and `data-legacy.sql` | Each data source runs its own scripts. Legacy runs the same files; Flyway creates the modern tables from `db/migration/V1__create_modern_tables.sql` (ADR-20, section 1C), and the migration utility fills them | Same | Task 1 / S1.1 |
| **Schema** | `CDW_*` tables: VARCHAR only, natural string keys, no foreign keys, copied borrower data, abbreviated codes | Both schemas exist. Modern follows `modern_tables.sql` exactly: 4 tables, foreign keys, 6 indexes, defaults. The deviations M1 to M3 are listed in section 3.5 | Modern schema is the system of record; legacy is unchanged | Task 1 / S1.1 |
| **Entities** (field detail in section 3.4) | `entity.Legacy*`: all `String`, no relationships | `legacy.entity.Legacy*` (moved, logic unchanged) **and** new `entity.*`: typed fields, enums, `@ManyToOne` / `@OneToMany` | `entity.*`; `legacy.entity.*` `@Deprecated` | Task 1 / S1.3, Task 5 / S5 |
| **Repositories** | `Legacy*Repository`; the payment sort compares text | Both sets. Modern: `findByExternalId`, `findByAccountNumber`, related rows loaded in the same query. Payments come sorted by `payment_date DESC, external_id DESC` (ID2) | Modern repositories only on the request path | Task 1 / S1.4 |
| **Service abstraction** | Controllers inject the concrete `LoanService`; no abstraction | `LoanOperations`, with `LegacyLoanServiceAdapter` (S0B), `service.LoanService` (S3) and `MigrationLoanService` (S3B); chosen by `app.loan-service.mode` (section 4.8) | `LoanOperations` with `mode=modern`. The adapter stays as the configuration rollback until legacy is retired. The `migration` package is deleted as one folder when the rollback window ends, right before legacy (notes section 17; kept in this exercise) | S0B, S3, S3B |
| **Service logic** | `LoanService` reads legacy and does all the conversion | `LoanService` **frozen** (R2). `service.LoanService` builds the same DTOs from typed entities. `MigrationLoanService` calls one or both, compares and times them | `service.LoanService` | Task 3 / S3, S3B |
| **Request routing** | Always legacy | `mode=migration`; the `MigrationRoute` is changed **at runtime** with no restart: `LEGACY_ONLY`, then `BOTH_RETURN_LEGACY`, then `BOTH_RETURN_MODERN`, then `MODERN_ONLY` | `mode=modern` (chosen at startup): `service.LoanService` only | S3B |
| **Data migration** | None | Separate utility (`--migrate`, same jar): backup, migrate, integrity checks, change log, exit 0/1 (sections 4.4 and 4.7). Cutover is blocked unless no rows are rejected (D3, D4) | Used for the production cut-over, kept through the rollback window for re-migration after a rollback, then deleted with the `migration` package (notes 17.2 and 17.3, documented only) | Task 2 / S2 |
| **Backup and rollback** | None | Verified backup before every run. Rollback is `mode=legacy` (original code), a `RUNSCRIPT` restore, or redeploying the S0 tag (section 4.7) | Same; `mode=legacy` is kept as long as the legacy source exists | S2.0 |
| **Transactions** | Open-in-view on by default; no explicit transactions | Two `EntityManagerFactory` beans (one per database). Open-in-view covers only the `@Primary` one and is not relied on. Legacy repositories use the legacy transaction manager; `service.LoanService` is `@Transactional(readOnly)` on the modern one | Same | S1, S3 |
| **Configuration** | `spring.datasource.*`, `spring.sql.init.*` | `spring.datasource.*` (typed schema) and `app.datasource.legacy.*`, `app.migration.enabled`, `app.backup.*`, `app.loan-service.mode=migration` plus `app.loan-service.migration.route` (section 4.6) | `app.loan-service.mode=modern` | S1.2, S3B, S5 |
| **Tests** | `contextLoads` only | Golden API regression in every mode, legacy code integrity and boundary checks, legacy wiring, schema and mapping conformance, migration, parallel run (section 7) | Same suite; `mode=modern` is the default run | Task 4 / S0 to S4 |
| **Documentation** | README, `MIGRATION_TASKS.md`, `column_mappings.md`, `CHANGELOG.md` | Plus `docs/stories/*`, `docs/test-reports/*` | Plus `DATA_SOURCE_MIGRATION_NOTES.md` with intentional differences ID1 and ID2 and known limitations KL3 to KL9; `modern_tables.sql` updated for M1 | Task 5 / S5 |
| **Unchanged in every state** | Controller logic, DTOs, REST paths and JSON (R1), `RuntimeException` → default 500 error handling, Java 17, Spring Boot 3.2.3, Maven | Same | Same | — |

### 4.1 Component view

```mermaid
flowchart LR
    subgraph API["Web layer (injects LoanOperations; type change only)"]
        LC[LoanController]
        BC[BorrowerController]
    end
    subgraph SVC["Service layer"]
        OPS{{"LoanOperations (interface)"}}
        LAD["LegacyLoanServiceAdapter"]
        LS["legacy.service.LoanService (logic UNCHANGED)"]
        MS2["service.LoanService (NEW)"]
        MLS["MigrationLoanService (NEW)<br/>route enum, compare, time"]
    end
    subgraph LEG["Legacy persistence (existing)"]
        LR["legacy.repository.Legacy*"]
        LE["legacy.entity.Legacy*"]
        LDS[("H2 loandb · LEGACY schema<br/>schema/data-legacy.sql")]
    end
    subgraph MIG["Migration (NEW)"]
        MRUN["MigrationRunner<br/>(--migrate utility)"]
        MSV[LegacyToModernMigrationService]
        VP[LegacyValueParser]
        CM[LegacyCodeMapper]
        REC[MigrationReconciliation]
    end
    subgraph MOD["Modern persistence (NEW)"]
        MR["repository.*"]
        ME["entity.*"]
        MDS[("H2 loandb · MODERN schema<br/>Flyway V1")]
    end
    LC --> OPS
    BC --> OPS
    OPS -->|mode=legacy| LAD --> LS --> LR
    OPS -->|mode=migration| MLS
    MLS --> LS
    MLS --> MS2
    OPS -->|mode=modern| MS2 --> MR --> ME --> MDS
    MRUN --> MSV
    LR --> LE --> LDS
    MSV -. JdbcTemplate read .-> LDS
    MSV --> VP
    MSV --> CM
    MSV -. JdbcTemplate write .-> MDS
    REC -. JdbcTemplate counts/sums .-> LDS
    REC -. JdbcTemplate counts/sums .-> MDS
```

### 4.2 How the state changes, story by story
| After story | Serves the API | Modern DB | Expected regression result |
|---|---|---|---|
| S0 (baseline) | Legacy | Not present | Golden files recorded |
| S0B (interface) | Legacy (`mode=legacy`, original `LoanService`) | Not present | **Exact match** |
| S1 (modern schema and data sources) | Legacy | Empty, schema validated | **Exact match** |
| S2 (migration) | Legacy | Filled by `--migrate` | **Exact match** |
| S3 (modern service) | Legacy by default; `mode=modern` tested | Filled by `--migrate` | **Exact match** for `mode=legacy`; **approved match** (exact except ID1/ID2, section 9B) for `mode=modern` |
| S3B (parallel run) | Migration mode, stages 1 to 4, then `mode=modern` | Filled by `--migrate` | **Exact match** when legacy is returned; **approved match** when modern is returned |
| S5 (cleanup) | Modern | Filled by `--migrate` | Same as S3 |

### 4.3 Two data sources, one database (Task 1)
**Assumption AS1: one database, two schemas** (full reasoning, evidence and alternatives in section 1B; ADR-19). Task 1 requires a second *data source*, and the Task 2 script and bonus comparison queries need SQL that reads both sides, so both data sources point at one H2 database `loandb`:
- **Legacy data source:** `jdbc:h2:file:./data/db/loandb;AUTO_SERVER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS LEGACY\;SET SCHEMA LEGACY` (in `application.properties` the `\;` is written `\\;`). The unchanged `schema-legacy.sql` and `data-legacy.sql` create their tables in `LEGACY`, because their table names have no schema prefix.
- **Modern data source:** the same database with `SET SCHEMA MODERN`.
- **File-based, so the separate migration utility can reach it (section 4.4):** the unchanged `schema-legacy.sql` and `data-legacy.sql` run only while `LEGACY` has no tables, so they seed it once. Flyway creates and versions the `MODERN` tables (section 1C). Only the utility fills `MODERN`. Deleting `./data/db/` resets everything.
- **Legacy mode needs no migration:** `mode=legacy` starts and serves the API on a database that was never migrated. It reads only `LEGACY`; the primary factory uses `ddl-auto=none` in legacy mode and `validate` only in `modern` and `migration` mode, and the empty-`MODERN` check also runs only in those two modes. `LegacyModeWithoutMigrationTest` (S2) proves it: on a fresh database, with no `--migrate` run and with the `MODERN` schema dropped, the server starts in `mode=legacy` and the golden replay matches exactly.
- **Flyway for `MODERN` only (ADR-20, section 1C):** Spring Boot runs Flyway on the `@Primary` data source (`MODERN`) at start-up in every mode, before Hibernate checks the tables. Flyway never touches `LEGACY`.
- **Hibernate default schema per factory:** each configuration class sets `hibernate.default_schema` on its own factory (`LEGACY` or `MODERN`). It is not set globally in `spring.jpa.properties`, because that would apply to both factories.
- **Separation:** each data source has its own connection pool, factory, transaction manager and entity packages. Cross-schema SQL is used only by the migration's reconciliation and by `docs/reconciliation-compare.sql`. The services never use it.
- **Legacy is never written:** the legacy data source is used only in read-only transactions. Check 3 of the utility sequence (section 4.7) and integrity check I8 compare the `LEGACY` schema with the S0 baseline.

There are two `@Configuration` classes in a new `config` package. Each one defines:
- `DataSourceProperties`, bound to `app.datasource.legacy.*` or to the standard `spring.datasource.*`, and the `DataSource` built from it;
- a `LocalContainerEntityManagerFactoryBean` built with Boot's `EntityManagerFactoryBuilder`, so the existing `spring.jpa.*` settings still apply, and scanning only its own entity package;
- a `JpaTransactionManager`;
- `@EnableJpaRepositories(basePackages, entityManagerFactoryRef, transactionManagerRef)`, scanning only its own repository package;
- legacy only: a `DataSourceScriptDatabaseInitializer` (a Spring Boot class) that runs the unchanged legacy scripts while `LEGACY` is empty. The modern schema comes from Flyway, and `spring.sql.init.mode=never` stops Boot's own script runner.

| Unit | Packages | Scripts | DDL check |
|---|---|---|---|
| `legacy` (`legacy.config.LegacyDataSourceConfig`) | `legacy.entity`, `legacy.repository` (moved in S0B, logic unchanged) | `schema-legacy.sql`, `data-legacy.sql` (unchanged) | `none` (as today) |
| primary (`config.DataSourceConfig`, `@Primary`) | `entity`, `repository` | Flyway `db/migration/V1__create_modern_tables.sql` (new, from `data/modern-schema/modern_tables.sql`) | `validate` in `modern` and `migration` mode; `none` in `legacy` mode |

We define our own `EntityManagerFactory` beans **because there are two data sources** (one per schema): Spring Boot auto-configures only one, and each data source needs its own factory bound to its own entity packages and transaction manager. Consequences:
- The legacy data source is now built by our configuration class instead of auto-configuration. The golden comparison in `exact` mode proves this changes nothing.
- Open-in-view is expected to stay registered by Boot, but applied only to the `@Primary` factory; S1 confirms this with a test instead of assuming it. Either way, we don't rely on open-in-view for lazy loading. `service.LoanService` declares `@Transactional(readOnly = true, transactionManager = "transactionManager")`, and each modern finder loads its related rows in the same query (`@EntityGraph` or `JOIN FETCH`), so there is no N+1 query problem. The legacy `LoanService` needs no change: its entities have no relationships.

### 4.4 Migration (Task 2)
- **`LegacyToModernMigrationService.migrate()`** reads the `LEGACY` tables and writes the `MODERN` tables with `JdbcTemplate`, in parent-first order: borrowers, then products, then loan accounts, then payments. Lookup maps resolve foreign keys: `external_id → borrowers.id` and `code → loan_products.id`, then `account_number → loan_accounts.id` for payments.
- **`LegacyValueParser`** has no Spring dependencies. It converts dates (`MM/dd/uuuu`, strict), amounts (remove commas, `BigDecimal`, reject values that don't fit the column's precision and scale) and integers. Blank values become `null`.
- **`LegacyCodeMapper`** expands the codes listed in `column_mappings.md` (`ACT→ACTIVE`, `CLO→CLOSED`…). An unknown code makes the row invalid. A missing or blank optional code (such as `PROP_TYP_CD`) is stored as `NULL`, never as a display value like "Unknown". Display defaults are applied only at output, in `service.LoanService`'s DTO mapping ("Unknown" for a `NULL` `property_type`, as the legacy API does), and a migration test checks that no stored value equals "Unknown".
- **Bad rows.** A row with an invalid value, a missing required field, an orphaned reference or a duplicate natural key is **rejected, not guessed at**. The `MigrationReport` records the table, the legacy key and the reason. Children of a rejected parent are rejected too.
- **Database errors.** All writes run in one modern transaction, so the migration either finishes completely or makes no changes.
- **Idempotency.** Rows whose natural key already exists in the modern tables are skipped, so running the migration a second time inserts nothing.
- **`MigrationReconciliation`** uses `JdbcTemplate` SQL to compare row counts and the sum of every amount column (legacy values parsed, modern values queried) and to check for orphaned foreign keys. This covers Task 2's "row counts match, amounts match" check and is the start of the bonus reconciliation queries.
- **`MigrationRunner`** runs only in the separate migration utility (`--migrate`, below), never in the server. It logs the report and sets the exit code.

**Separated, switchable and removable (same rules as the rest of `migration`, section 4.8).**

| Rule | How it's achieved |
|---|---|
| Own package | Everything for the data migration lives in `com.workshop.loanservice.migration.utility`: `MigrationConfig`, `MigrationRunner`, `LegacyToModernMigrationService`, `PaymentIdAssigner`, `LegacyValueParser`, `LegacyCodeMapper`, `MigrationReconciliation`, `MigrationReport`, `MigrationChangeLog`, `DatabaseBackupService` and `BackupManifest`. The queries are in `src/main/resources/sql/reconciliation.sql` |
| Dependencies point inward only | Nothing outside `migration` imports anything in it, enforced by `MigrationBoundaryTest` (section 4.8, *Designed for removal*). Inside, `admin` reuses `utility.MigrationReconciliation` for the integrity checks |
| Can be switched off | `MigrationConfig` is `@ConditionalOnProperty(app.migration.enabled=true)`. With `false` (always the case in the server), no migration bean is created: no backup, no migration. Only `--migrate` turns it on, for that process alone. The one exception is the read-only `MigrationReconciliation`, which the server creates only in `mode=migration` for the admin integrity checks |
| Legacy mode needs no migration | `mode=legacy` never depends on `MODERN` being migrated (section 4.3, `LegacyModeWithoutMigrationTest`) |
| Clear failure when not migrated | If `mode` is `modern` or `migration` and the `MODERN` schema is empty, server start-up fails with "MODERN schema is empty: run `java -jar loan-service.jar --migrate` first", instead of serving empty results |
| Removable later | Documented in S6, not done in this exercise. When the rollback window ends: delete the `migration` folders in one step (section 4.8, *Designed for removal*): the package, `src/main/resources/migration/` (properties and `sql/reconciliation.sql`, which stays as `docs/reconciliation.sql`) and the matching test folders |

**How the migration is run: a separate utility, not the server (Task 2: "Create a migration utility").**

The server process never migrates. The migration runs as its own short-lived process from the **same jar and the same main class**, selected by a command-line switch:

```bash
java -jar target/loan-service.jar --migrate                                 # backup, migrate, check, report, exit
java -jar target/loan-service.jar --migrate --app.backup.restore-from=./backups/<run>   # L2 restore, then exit
./mvnw spring-boot:run -Dspring-boot.run.arguments=--migrate                # same, through Maven
```

- **Start-up:** `LoanServiceApplication.main` is plumbing and gets about 3 lines. If `--migrate` is present, it starts Spring with `WebApplicationType.NONE` and `app.migration.enabled=true`, and exits with the command's exit code.
- **Exit codes:** `0` when every step passed; `1` on any failure (backup, rejected rows, integrity check, change log write).
- **Sequence (`MigrationRunner`):** backup (section 4.7), migrate (one transaction), integrity checks I1 to I11 and DQ1 before commit, commit, restart the payment ID sequence, then write the report, the change log and the manifest, and exit.
- **Persistent database (consequence):** a separate process can't see a server's in-memory database, so H2 becomes **file-based**: `./data/db/loandb` (ignored by git). `AUTO_SERVER=TRUE` lets the utility and the server open it at the same time.
- **Server start-up:** the server runs with `app.migration.enabled=false`, so no migration bean that writes data exists in it. In `mode=modern` or `mode=migration` with an empty `MODERN` schema, start-up fails with "MODERN schema is empty: run `java -jar loan-service.jar --migrate` first". `mode=legacy` needs no migration.
- **Tests:** the tests run the same utility in-process (`SpringApplication.run(LoanServiceApplication.class, "--migrate", …)` and the `MigrationRunner` bean) on in-memory databases (section 7.7), and assert the exit code, report and change log.

Re-running is harmless: rows whose natural key already exists in `MODERN` are skipped and counted in the report.

**Payment IDs (DV1, DV2).** `PMT_SEQ_NBR` (for example `PMT-2025120001`) is the payment ID the API returns. It is text with a prefix, so it can't go into `id BIGINT` as it is.

| Step | Rule | Change-log entry |
|---|---|---|
| 1. Keep the value | The exact legacy value is stored in the new column `payments.payment_id VARCHAR(20) NOT NULL UNIQUE` (DV1). The API returns it as `paymentId` | — (straight copy) |
| 2. Derive `id` where possible | If the value matches `PMT-` followed by 1 to 18 digits, the number is at least 1, and it isn't already used in `MODERN.payments.id` or by an earlier row in this run, `id` = that number (`PMT-2025120001` becomes `2025120001`) (DV2) | `ID_DERIVED`, counted per run |
| 3. Otherwise generate it | `id` = the next number above the highest ID used so far | `ID_GENERATED`, one line per row, with the reason `NOT_NUMERIC`, `OUT_OF_RANGE` or `ID_TAKEN` |
| 4. Order | Pass 1 inserts every derivable row, then pass 2 the rest, in the same transaction. The utility hands out the step-3 numbers itself, because in H2 a DDL statement (restarting the identity) would commit the transaction early | — |
| 5. After commit | `ALTER TABLE payments ALTER COLUMN id RESTART WITH <highest id + 1>`, so rows the application inserts later can never collide with a migrated ID | `SEQUENCE_RESTARTED`, once |

On the seed data, all 10 IDs are derivable and unique: `2025110001` to `2025110005` and `2025120001` to `2025120005`. Tests cover a non-numeric ID, a collision (`PMT-12` and `PMT-012`) and a re-run.

**Writes use `JdbcTemplate` (resolves question 5, ADR-03).** JPA can't set an explicit value on a generated `id`, and batched JDBC also keeps the benchmark data load fast. The migration reads and writes with `JdbcTemplate`, and the entities and repositories serve the application. This matches the repository name, "jdbc-normalization".

**Change log: every data change is recorded.**
- **Per row:** each row where the stored data differs from a straight copy or a standard conversion from `column_mappings.md` gets one line in `migration-changes.csv`:
  - `ID_GENERATED`;
  - `BLANK_TO_NULL` and `TRIMMED`, only for columns the API does not return;
  - `KEPT_AS_STORED`: a blank or padded value in a column the API returns (C15), or a padded key or reference (C16), stored unchanged;
  - `REJECTED`, with the reason;
  - `CHILD_OF_REJECTED`;
  - `DUPLICATE_SKIPPED`;
  - `ALREADY_MIGRATED_SKIPPED`;
  - `DATA_QUALITY`, with the rule ID (DQ1): a problem already in the source data, copied unchanged and never corrected by the migration.
- **Columns:** `run_id, table, legacy_key, column, legacy_value, stored_value, change, reason`. SSN, email and phone values are masked.
- **Counts only:** the standard conversions are summarised per column in the report, because they are the documented mapping and not a data change: date and amount parsing, code expansion, dropped denormalized columns and `ID_DERIVED`.
- **Audit log:** every line is also written to the `MIGRATION_AUDIT` logger, which writes to its own file `logs/migration-audit.log` (approved by Rakhitha). It never rotates or deletes itself, and is kept and archived with the release. A file rather than a database table, because a table in `MODERN` would be wiped by the restore it should record. The appender is set up in code inside `migration` (`MigrationAuditLogConfig`), so it is removed with the package.
- **Where it's saved:** `${app.migration.report-dir}/<run>/` (default `./migration-reports/`, ignored by git) holds `migration-report.json`, `migration-changes.csv`, `migration.log` (this run's `MIGRATION_AUDIT` lines) and `backup-manifest.json`.
- **Seed run committed to the repo (S2):** the four files from the `--migrate` run on the existing seed data are committed to `docs/test-reports/02-migration/`. They are committed even if the change log holds only its header and the summary counts, because that is the proof that no row was changed beyond the mapping. Later runs are not committed (evidence policy, section 7.4): `ModernSeedFixtureIT` proves that the final code still produces the committed seed output. The files are never re-recorded and are kept under the S6 retention rule.
- **Fail-safe:** if the change log can't be written, the run fails with exit code `1` and the transaction is rolled back. No change goes unrecorded.

### 4.5 Switching the application to the modern schema (Task 3)
- **Task 3 step 1 ("Update `LoanService.java` to use modern repositories") is met by name and content:** the final `service/LoanService.java` is a new class on the typed repositories. The original moves unchanged to `legacy/service/LoanService.java` (ADR-18), so the baseline and the rollback stay valid. Controllers and DTOs keep the same contract.
- **No `@Service` on the new `LoanService`.** The original keeps its `@Service` (it is frozen), so it owns the default bean name `loanService`. `LoanServiceSelectionConfig` creates the new class as a `@Bean` with its own name. `MigrationLoanService` and the adapter only use the `LoanOperations` interface, so no file imports both `LoanService` classes.
- **`service.LoanService`** uses `findByAccountNumber`, `findByExternalId`, the borrower's loans, and payments by loan, each loading related rows in the same query. It returns payments sorted by the real date, newest first, with the payment ID as a tie-breaker (ID2), and amounts at their column scale (ID1, ADR-07). It copies `BigDecimal` values, formats `LocalDate` as `MM/dd/yyyy`, and maps enums to the labels the API uses today with exhaustive `switch` expressions. The borrower name comes from the borrower foreign key.
- **Not-found errors** throw the same `RuntimeException("Loan not found: …")` and `("Borrower not found: …")` messages, so the existing mechanism gives the same 500 response.
- **Transactions.** `@Transactional(readOnly = true, transactionManager = "transactionManager")` is declared on `service.LoanService` only. The legacy `LoanService` keeps working as it does today: its entities have no relationships, so there is nothing to load lazily.
- **Cutover** is done by configuration, in the stages listed in section 8.2 (S3B). It is not a code switch.

### 4.6 Configuration (Task 5)
| Setting | Legacy (today) | Transition (S3B parallel run) | Proposed (after S5) |
|---|---|---|---|
| Data source | `spring.datasource.url=jdbc:h2:mem:legacydw…` | `app.datasource.legacy.url=jdbc:h2:file:./data/db/loandb;…;SET SCHEMA LEGACY` and `spring.datasource.url=jdbc:h2:file:./data/db/loandb;…;SET SCHEMA MODERN` (one file database, AS1) | Same as transition |
| Schema scripts | `spring.sql.init.schema-locations=classpath:schema-legacy.sql` and `data-locations=classpath:data-legacy.sql` | Legacy: same files, run by the legacy initializer. Modern: Flyway (`spring.flyway.*`, `db/migration/V1__create_modern_tables.sql`) | Same as transition |
| Migration | — | Server: `app.migration.enabled=false`. Utility: `--migrate` | Same |
| Backup | — | `app.backup.dir=./backups`, `app.backup.required=true` | Same |
| Service mode | — (concrete `LoanService`) | `app.loan-service.mode=migration`, `app.loan-service.migration.route=LEGACY_ONLY` (then changed at runtime) | `app.loan-service.mode=modern` |
| Runtime switch | — | `app.loan-service.runtime-switch.enabled=true`; the route is changed with `POST /admin/loan-service/route` (admin port 8081) | Not available (`mode=modern`, controller not registered) |
| Admin access | — | `app.admin.address=127.0.0.1`, `app.admin.port=8081` (admin page and route API on this port only) | Removed with the module (production step, documented in S6) |
| Rollback switch | — | Route back to `LEGACY_ONLY` or `BOTH_RETURN_LEGACY` at runtime (instant), or `app.loan-service.mode=legacy` plus a restart | `app.loan-service.mode=legacy` or `migration`, plus a restart |

```properties
# Proposed (after S5)
spring.datasource.url=jdbc:h2:file:./data/db/loandb;AUTO_SERVER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS MODERN\\;SET SCHEMA MODERN
app.datasource.legacy.url=jdbc:h2:file:./data/db/loandb;AUTO_SERVER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS LEGACY\\;SET SCHEMA LEGACY
spring.sql.init.mode=never                         # legacy seed runs through its own initializer
spring.flyway.schemas=MODERN                       # Flyway manages MODERN only, never LEGACY
spring.flyway.default-schema=MODERN
spring.flyway.locations=classpath:db/migration
spring.flyway.clean-disabled=true
app.migration.enabled=false                        # server never migrates; --migrate turns it on for the utility process only
app.migration.report-dir=./migration-reports
app.loan-service.mode=modern
```
The legacy data source is still needed: it is the source for the migration utility and the rollback path. Its entities, repositories and `LoanService` are marked `@Deprecated`, and with `mode=modern` no request reaches them.

### 4.7 Data backup and rollback

**Goal:** before any migration step writes data, take a verified backup, so every run can be rolled back.

**Mechanism.** H2 has built-in SQL commands for this, so no new library is needed:
- `SCRIPT TO '<file>' SCHEMA <name>` exports one schema (tables and all rows) as a SQL file.
- `RUNSCRIPT FROM '<file>'` loads that file back.

`DatabaseBackupService` (in the `migration` package) runs these commands with `JdbcTemplate`, once per schema (`LEGACY` and `MODERN`).

**Utility sequence (`MigrationRunner`, `--migrate`):**

| Step | What happens | If it fails |
|---|---|---|
| 0. Pre-flight backup | Write `legacy.sql` and `modern.sql` to `${app.backup.dir}/<timestamp>/`, plus `manifest.json`. The manifest holds row counts and amount totals per table, a SHA-256 hash of each file and the commit SHA. Then check that each file exists, isn't empty and matches its hash | The migration doesn't run and the utility **exits with code 1** (`app.backup.required=true`). Writing data without a verified backup is not allowed |
| 1. Migrate | One modern transaction (section 4.4) | Transaction rolled back; the modern tables are unchanged (L1 below) |
| 2. Reconcile before commit | Integrity checks I1 to I11 and DQ1 run inside the same transaction | Mismatch: rolled back (L1), exit code 1 |
| 3. Check legacy is untouched | Legacy counts and totals after the run are compared with the manifest. The legacy side is only ever read (read-only transactions) | Exit code 1, and the backup files are named in the log |

**Rollback levels:**

| Level | When | How |
|---|---|---|
| L1, transaction | Database error or reconciliation mismatch during the migration | Automatic rollback; nothing is committed |
| L2, data restore | A problem found **after** a successful run | Run `java -jar loan-service.jar --migrate --app.backup.restore-from=<backup dir>`. The utility checks the manifest hashes, empties the `MODERN` schema only, runs `RUNSCRIPT`, checks the counts against the manifest and skips the migration. It can also be done by hand from `/h2-console`. Legacy can be restored the same way, though it should never need to be |
| L3, application | API regression found after cutover | Set `app.loan-service.mode=legacy` and restart. This runs the **original, unchanged** `LoanService` (section 4.8). Redeploying the previous story's tagged commit is the fallback |

**Baseline data snapshot (S0).** In S0, before anything else runs, the same `SCRIPT … SCHEMA LEGACY` export is saved as `docs/test-reports/00-baseline/legacy-data.sql`, with its manifest. It contains only the seed data that is already in the repo. It is the data-level "before" record, next to the API golden files.

**File database note.** The database is now a file (`./data/db/loandb`), so migrated data survives restarts and the backup is a real recovery point. Only the tests use in-memory URLs.

**Configuration:**
```properties
app.backup.dir=./backups
app.backup.required=true
# app.backup.restore-from=./backups/20261202-101500
```
`backups/` is added to `.gitignore`.

**Rollback by phase**

| Phase | What can go wrong | Rollback | Lands on |
|---|---|---|---|
| Legacy (S0) | — | — | The original code |
| Transition, before S3B (`mode=legacy`) | A wiring change from S1 or S2 | Revert the story branch, or redeploy the previous story tag | Original `LoanService`, through the verified adapter |
| Transition, S3B stages 1 to 4 (`mode=migration`) | Mismatches or errors on the modern side | **At runtime:** `POST /admin/loan-service/route` (admin port 8081) to `BOTH_RETURN_LEGACY` or `LEGACY_ONLY`, with no restart. Or `mode=legacy` plus a restart | Original `LoanService`; caller impact is zero in stage 2 |
| Transition: data problem | Bad migrated data | L2 restore (`RUNSCRIPT`), or re-run `--migrate` after emptying `MODERN` | A verified backup |
| Proposed (`mode=modern`) | Regression found after cutover | `mode=legacy`, then a restart; the last resort is redeploying the **S0 tag** (purely original code) | The original code |


### 4.8 Service abstraction, implementation selection and parallel run

**Principle: the legacy code path is frozen.** `LoanService`, the `Legacy*` entities and repositories, and `schema-legacy.sql` / `data-legacy.sql` are **not edited** until S5. The service-level design follows Rakhitha's proposal; the refinements I recommend as architect are explained below.

**Findings: how calls reach the repositories today**
- **Controllers depend on the concrete class.** `LoanController` and `BorrowerController` inject the concrete `LoanService` class: `private final LoanService loanService;`.
- **The service uses the repositories directly.** `LoanService` (`@Service`, no interface) injects the four `Legacy*Repository` interfaces and calls them directly. The legacy string conversion is in its private helpers.
- **Consequence:** there is no abstraction at any layer, so one is needed. The cheapest place to add it, and the one that changes the least, is **between the controllers and the service**.

**Design**

```mermaid
flowchart LR
    LC[LoanController] --> OPS
    BC[BorrowerController] --> OPS
    OPS{{"LoanOperations (interface)<br/>one active implementation, chosen by<br/>app.loan-service.mode"}}
    OPS -->|mode=legacy| LA["LegacyLoanServiceAdapter<br/>(delegates only)"] --> LS["LoanService<br/>(UNCHANGED)"] --> LR["Legacy* repositories"]
    OPS -->|mode=migration| MIG["MigrationLoanService (NEW)<br/>route enum, compare, time"]
    MIG -->|LEGACY_ONLY / BOTH_*| LS
    MIG -->|MODERN_ONLY / BOTH_*| MS["service.LoanService (NEW)"]
    MIG --> PR["ParallelRunComparator<br/>ParallelRunMetrics"]
    OPS -->|mode=modern| MS --> MR["modern repositories"]
```

| Component | Role | Change to existing code |
|---|---|---|
| `service.LoanOperations` | Interface with today's 5 public `LoanService` methods and identical signatures, returning the existing DTOs | New |
| `LoanController`, `BorrowerController` | Inject `LoanOperations` instead of `LoanService` | **Field and constructor type only**; no logic change |
| `service.LoanService` | The original legacy implementation | **None** (the file stays identical to `main`) |
| `service.LegacyLoanServiceAdapter` | Implements `LoanOperations` and forwards each call to `LoanService` unchanged. It has no logic | New |
| `service.LoanService` (new) | Implements `LoanOperations` on the typed repositories; created as a `@Bean` by `LoanServiceSelectionConfig` (no `@Service`). It maps typed entities to the **same DTOs**: `LocalDate` formatted as `MM/dd/yyyy`, enums mapped to the legacy labels. Not-found throws the **same** `RuntimeException("… not found: …")`. Read-only transactions on `transactionManager` | New |
| `migration.parallelrun.MigrationLoanService` | Implements `LoanOperations`. **At the start of each call** it reads the current `MigrationRoute` once from `MigrationRouteHolder`, calls the legacy and/or modern implementation, returns the chosen result, compares the two DTO results and times both calls | New |
| `migration.parallelrun.MigrationRoute` | Enum with exactly 4 values: `LEGACY_ONLY`, `MODERN_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`. Each value defines which sides are called and which result is returned, so **an inconsistent setting can't be expressed** | New |
| `migration.parallelrun.MigrationRouteHolder` | Holds the live `MigrationRoute` in an `AtomicReference`. Starts from `application.properties`. `set()` swaps it atomically, and every change is logged with the old value, the new value and the time | New, only in `mode=migration` |
| `migration.admin.MigrationAdminController` | Runtime switch, served only on the **admin port** (A2): `GET /admin/loan-service/route`, `GET /admin/loan-service/metrics` (read-only), `GET /admin/admin.html` (the admin page), and form `POST /admin/loan-service/route` and `POST /admin/loan-service/metrics/reset`. An unknown value gets **400** from Spring's standard request binding | New. **Registered only when `mode=migration` and `app.loan-service.runtime-switch.enabled=true`**; removable (S6) |
| `migration.parallelrun.ParallelRunConfig`, `migration.admin.AdminConnectorConfig`, `migration.admin.AdminPortFilter` | Contribute the `migration` `LoanOperations` bean, the loopback-only admin connector, and the port, `Origin` and token checks (A1 to A4) | New; removable (S6) |
| `config.LoanServiceSelectionConfig` | Exposes the `@Primary LoanOperations` bean for `mode=legacy` (the default) and `mode=modern`, chosen **at startup**; the `migration` bean comes from the removable `migration.parallelrun` package. The mode itself never changes at runtime. Logs the active mode and route at startup. An unknown mode or route value fails startup (standard Spring enum binding) | New |

**Configuration**
```properties
# Which implementation the controllers get: legacy | migration | modern
app.loan-service.mode=legacy
# Only used when mode=migration
app.loan-service.migration.route=LEGACY_ONLY       # LEGACY_ONLY | MODERN_ONLY | BOTH_RETURN_LEGACY | BOTH_RETURN_MODERN
app.loan-service.migration.discrepancy-check.enabled=true     # compare legacy/modern and ERROR-log differences (R3); false = timings only
# Runtime switch: only takes effect when mode=migration
app.loan-service.runtime-switch.enabled=false
app.admin.address=127.0.0.1                        # admin connector: local machine only
app.admin.port=8081
```

**Two levels of switching**

| Level | What changes | How | When it takes effect | Available in |
|---|---|---|---|---|
| **Implementation (class)** | `legacy` adapter / `MigrationLoanService` / `service.LoanService` | `app.loan-service.mode` in `application.properties` | At startup (restart needed) | Every mode |
| **Route (`MigrationRoute`)** | One of the 4 enum values | Startup default from `application.properties`; changed live with `POST /admin/loan-service/route` (admin port 8081) | On the **next request**, with no restart | `mode=migration` only, and only if `runtime-switch.enabled=true` |

This meets the workshop bonus "switch between legacy and modern data sources **at runtime**". In `legacy` and `modern` modes the route controller **isn't registered** (requests get 404), so nothing can change those modes at runtime. That keeps them simple and predictable.

Spring Boot 3.2 doesn't allow two `@ConditionalOnProperty` annotations on one class, so the controller uses `@ConditionalOnExpression("'${app.loan-service.mode}' == 'migration' and ${app.loan-service.runtime-switch.enabled:false}")`.

**Runtime consistency rules**
- **One route per request.** A request reads the route once. A change made while it runs never mixes routes within one call; the next request gets the new route.
- **No invalid states.** Every enum value is a valid, complete setting, so there are no combinations to validate. An unknown value is rejected by Spring's enum binding: startup fails for the properties file, and the controller returns 400 with the route unchanged.
- **Not persisted.** After a restart the route goes back to `application.properties`. That's the safe fallback, and the properties file stays the source of truth.
- **Metrics** are kept per route, so the numbers from before and after a switch don't mix. They can be reset with `POST /admin/loan-service/metrics/reset`.
- **Security.** See *Admin access control* below.
**Admin access control (the route switch is never public)**

| # | Control | How | New library? |
|---|---|---|---|
| A1 | **Exists only during migration** | `ParallelRunConfig` is `@ConditionalOnExpression("'${app.loan-service.mode}' == 'migration' and ${app.loan-service.runtime-switch.enabled:false}")` for the admin parts. In `legacy` or `modern` mode the admin code isn't loaded, so `/admin/**` returns 404 | No |
| A2 | **Separate admin port, local machine only** | `AdminConnectorConfig` adds a second Tomcat connector on `app.admin.address=127.0.0.1` and `app.admin.port=8081`, through Spring Boot's `WebServerFactoryCustomizer`. `AdminPortFilter` returns 404 for `/admin/**` on the public port (8080) and for `/api/**` on the admin port. Users only reach 8080; 8081 can't be reached from outside the machine | No |
| A3 | **Blocks requests from other websites** | A route change is a form `POST` from the admin page. `AdminPortFilter` requires an `Origin` header equal to `http://127.0.0.1:8081` (or `localhost`), and a one-time admin token. The token is generated at startup and printed once in the log, and the page asks for it. A hidden request from another site has neither | No |
| A4 | **Audit (stored in a file)** | One dedicated logger, `MIGRATION_AUDIT`, records every route change, metrics reset and integrity run, and rejected attempts. Each line has the time, action, old and new value, caller address and result. `MigrationAuditLogConfig` (in `migration`) writes it to its own non-rotating file `logs/migration-audit.log`, so it survives restarts and is never deleted automatically; `grep MIGRATION_AUDIT` lists it. The admin page shows the last 50 entries from memory | No |
| A5 | **Production authentication (documented, not built)** | Not needed, because the module is removed before production (S6). If it were ever kept: Spring Security with an `ADMIN` role on `/admin/**`, limited so its headers don't change `/api/**` (R1), and the gateway or firewall never routing to the admin port | Would add `spring-boot-starter-security` |

**Browser use.** On the machine that runs the app, open `http://localhost:8081/admin/admin.html`. The page has three parts:
- **Route:** the current route, with one button for each of the 4 routes.
- **Metrics:** the `ParallelRunMetrics` figures, with a reset button.
- **Integrity checks:** see below.

The last 50 audit entries are shown underneath. Every button sends a form `POST`. `GET /admin/loan-service/route`, `GET /admin/loan-service/metrics` and `GET /admin/integrity` are read-only, so you can check them from the address bar. A `GET` never changes state.
**Integrity checks (on the same admin page, kept minimal).** A fixed list of read-only checks compares legacy and modern data on request. There is no free-text SQL.

| # | Check | Pass when |
|---|---|---|
| I1 | Row counts per table | legacy − rejected = modern |
| I2 | Amount totals (`original_amount`, `current_balance`, `monthly_payment`, `payment_amount`…) | Legacy parsed total = modern total |
| I3 | Status and type counts | Legacy code counts = counts of the mapped modern enum values |
| I4 | Missing references (modern) | No loan without a borrower or product, and no payment without a loan |
| I5 | Required fields | No empty `NOT NULL` business fields in modern |
| I6 | Field-by-field per record | Each record's mapped values are equal on both sides |
| I7 | Rejected rows | Zero **unexplained** rejections in the last migration report: every rejected row is non-operational and has an approved reason category (`DUPLICATE`, `INCOMPLETE_INACTIVE`, `OBSOLETE`; R4). Any rejected operational record fails I7 |
| I8 | Legacy unchanged | `LEGACY` row counts, totals and schema-export hash equal the S0 baseline |
| I9 | Identity sequences | Each modern table's next generated `id` is above its highest `id` (on the seed data, payments restart at `2025120006`), so no new row after cut-over can collide with a migrated one (DV2) |
| I10 | Payment ID rule | Every `payment_id` equals its `PMT_SEQ_NBR`; every `id` is either the number derived from it or has an `ID_GENERATED` change-log line (DV1, DV2) |
| I11 | Correct foreign keys (Task 2: "correct FK references") | Cross-schema join: each modern loan's borrower `external_id` equals the legacy `BORR_ID` and its product `code` equals `PROD_CD`; each payment's loan `account_number` equals `LN_ACCT_NBR`. I4 only proves a parent exists; I11 proves it is the right one |
| DQ1 | No new data-quality issues (approved by Rakhitha) | The data-quality rules run on `LEGACY` before and on `MODERN` after the migration, and the findings must match exactly, by rule and record. A new finding fails the run (the migration introduced it); a missing one also fails (the data was changed). Rules: **DQ-P1** principal + interest + escrow ≠ total payment; **DQ-P2** late fee not included in the total; **DQ-P3** received date after payment date; **DQ-L1** delinquency days > 0 on an active loan; **DQ-B1** `BORR_SSN_LST4` equals the phone suffix (source only, because the column is dropped). Each finding is a `DATA_QUALITY` change-log line; the known findings are the baseline in the notes. New rules are added to the baseline before the run that uses them |

- **One source of SQL:** the queries live in `src/main/resources/migration/sql/reconciliation.sql`. `MigrationReconciliation` uses them in the migration utility (S2.3), the admin check reuses `MigrationReconciliation`, and B2 publishes the same file. They can't drift apart.
- **One database (AS1):** both schemas are in `loandb`, so each check is a single cross-schema query (for example a `LEFT JOIN` from `LEGACY.CDW_LN_ACCT` to `MODERN.loan_accounts`). The same queries are in `docs/reconciliation-compare.sql`.
- **I8, legacy unchanged:** row counts, totals and a hash of the `LEGACY` schema export, compared with the S0 baseline.
- **Safe to run:**
  - read-only transactions, so nothing is ever written;
  - one run at a time; a second request gets 409 while a run is in progress;
  - a 30-second timeout per query.
- **Endpoints:** `POST /admin/integrity/run` starts a run, with the token and `Origin` checks (A3). `GET /admin/integrity` shows the last result: per check, the expected and actual values, pass or fail, the run time and up to 20 IDs that don't match.
- **The page:** one "Run checks" button and the results table, next to the route buttons and the metrics. It's plain HTML with a little vanilla JavaScript, and no framework.
- **Removal:** the endpoints and page are in `migration.admin`, whose removal is documented in S6 (not done in this exercise). `MigrationReconciliation` and the SQL file stay with the migration utility.


**Designed for removal: one place (approved by Rakhitha).** Everything that goes away when the migration code is removed (the `--migrate` utility, the parallel run, the admin page, their settings, resources and tests) lives under one package, **`com.workshop.loanservice.migration`**, and matching `migration` folders. Nothing outside it depends on it, so removal is deleting those folders:

| Rule | How it's achieved |
|---|---|
| Self-contained module | `migration.utility` (the `--migrate` classes), `migration.parallelrun` (`MigrationLoanService`, `MigrationRoute`, `MigrationRouteHolder`, `ParallelRunComparator`, `ParallelRunMetrics`, `ParallelRunConfig`) and `migration.admin` (`MigrationAdminController`, `IntegrityCheckRunner`, `AdminConnectorConfig`, `AdminPortFilter`). Resources: `src/main/resources/migration/` (`migration.properties`, `sql/reconciliation.sql`, `admin.html`). Tests: `src/test/java/.../migration/` and `src/test/resources/migration/`. Flyway's `db/migration/` is not part of it: the schema history is permanent |
| Dependencies point inward only | `migration.*` uses `LoanOperations`, `LegacyLoanServiceAdapter`, `service.LoanService`, the repositories and the data sources. **No class outside `migration` imports it.** `LoanServiceSelectionConfig` only defines the `legacy` and `modern` beans; `ParallelRunConfig` contributes the `migration` bean itself. `LoanServiceApplication.main` only turns `--migrate` into properties and imports nothing from `migration` |
| Configuration in one file | Every migration-only property (`app.migration.*`, `app.loan-service.migration.*`, `app.loan-service.runtime-switch.*`, `app.admin.*`) lives in `src/main/resources/migration/migration.properties`, loaded by `spring.config.import=optional:classpath:migration/migration.properties`. The import is optional, so deleting the folder needs no change to `application.properties`. Only `app.loan-service.mode` stays there |
| Clear failure if it's missing | If `mode=migration` is set but the module has been removed, startup fails with "mode=migration requires the migration package" |
| Enforced by a test | `MigrationBoundaryTest` (plain JUnit, no ArchUnit) scans `src/main/java` and fails if any file outside `migration` imports `com.workshop.loanservice.migration`. It also fails if a migration-only property or resource is found outside the `migration` folders |
| Removal is proven, not promised | S5 runs a removal check on a scratch branch: delete the package, its resource and its tests, then run the full suite in `legacy` and `modern` modes. S6 documents the real removal as a production step; **in this exercise the code is kept** |

**Removal steps (documented in S6, carried out only when preparing for production, not in this exercise):**
1. Delete `src/main/java/.../migration/`, `src/main/resources/migration/`, `src/test/java/.../migration/` and `src/test/resources/migration/`, after archiving a copy of `reconciliation.sql` in `docs/`.
2. Nothing to edit in `application.properties` (the import is optional); check `app.loan-service.mode=modern`. Keep `logs/` and the reports: the audit trail is retained.
3. Run the full suite and API regression in `mode=modern`.
4. Log the change in `docs/CHANGELOG.md`.

No other file changes.


**Modes and routes**

| S3B stage | Mode | `MigrationRoute` | Calls legacy | Calls modern | Returns | Behaviour |
|---|---|---|---|---|---|---|
| Before S3B | `legacy` (default until cutover) | not used | yes (adapter) | no | legacy | Original `LoanService`, **exactly today's code path** |
| 1 | `migration` | `LEGACY_ONLY` | yes | no | legacy | Legacy only. Timing is still measured |
| 2 | `migration` | `BOTH_RETURN_LEGACY` | yes | yes | legacy | **Shadow run:** both are called and compared, the caller gets legacy |
| 3 | `migration` | `BOTH_RETURN_MODERN` | yes | yes | modern | **Parallel cutover:** both are called and compared, the caller gets modern |
| 4 | `migration` | `MODERN_ONLY` | no | yes | modern | Modern only. Timing is still measured |
| 5 | `modern` (target) | not used | no | yes | modern | `service.LoanService` directly, with no comparison overhead |

The enum is defined with the call plan on each value, for example `BOTH_RETURN_MODERN(callLegacy = true, callModern = true, returns = MODERN)`, so `MigrationLoanService` has no `if` combinations to get wrong.

**`MigrationLoanService` behaviour**
- **Order.** The side that serves the response is called first, then the other side, on the same thread, one after the other. The calls never share a transaction.
- **Errors on the response side,** including today's not-found `RuntimeException`, go to the caller unchanged. **The existing exception handling stays as it is.**
- **Errors on the other side** are caught and never change the response. They count as a discrepancy (outcome mismatch) and are logged as below.
- **Comparison is at DTO level,** so it compares exactly what the caller would get. It uses the same difference categories as the golden harness (section 7.3). Exception outcomes are compared too: both sides throwing the same exception type counts as a match.
- **Discrepancy logging (`ERROR`).** Every discrepancy goes to the dedicated logger `MIGRATION_DISCREPANCY` at `ERROR`, **only if `app.loan-service.migration.discrepancy-check.enabled=true`** (default `true` in migration mode; `false` in the `perf` profile). That covers a field difference or an outcome mismatch.
  - **Format:** one line per difference, for example `MIGRATION_DISCREPANCY op=getLoanById key=LN-… route=BOTH_RETURN_MODERN path=$.originalAmount legacy=… modern=… category=CHANGED_VALUE`. An outcome mismatch adds the exception type and message, plus the stack trace of the side that failed.
  - **Limits:** at most 20 lines per call, then a summary line with the total. Personal fields (email, phone) are masked in the values.
  - **Switched off (`discrepancy-check.enabled=false`):** `MigrationLoanService` skips the comparison and the logging completely and only records timings, so it adds no overhead (used for performance runs).
  - **Approved differences:** ID1 and ID2 (section 9B) are matched against `allowed-differences.json`, counted as `approvedDifferences`, and logged at `INFO`, not `ERROR`.
  - **Gate:** every discrepancy counts against the go-live gate (R3).
- **Performance.** `ParallelRunMetrics` keeps in-memory figures per operation and per side: call count, matches, mismatches, errors, and min/avg/p95/max response time (`System.nanoTime`). They are logged periodically and at shutdown, and tests can read them. This covers the bonus performance comparison (B3) with no new library. Calling one side first can bias its timing because of warm-up, so the benchmark test warms up first and alternates the call order.

**Rollback**
- **Runtime, during migration mode.** `POST` the route (admin page) to `LEGACY_ONLY` or `BOTH_RETURN_LEGACY`. It is instant, with no restart. This is why the cutover stages run in migration mode.
- **Code.** Setting `app.loan-service.mode=legacy` and restarting brings back the **original, unchanged code path**. Only the adapter and the controllers' field type sit in front of it, and S0B proves those exactly against the baseline.
- **Data.** Restores are covered in section 4.7. The legacy data is never written.

**Legacy code integrity guard (new test).** In S0 we record, from `main`, SHA-256 hashes of the **normalized** text of `LoanService.java`, the `Legacy*` entities and repositories, and the legacy SQL files in `src/test/resources/golden/legacy-integrity.sha256`. Normalizing removes only the `package` line, `import` lines and `@Deprecated` lines. `LegacyCodeIntegrityTest` finds each file in its new `legacy.*` location and fails if the normalized hash differs, so the S0B move and the S5 `@Deprecated` are allowed and any other edit is caught. The manifest never needs updating.

**Legacy boundary and parsing guard (new test, S0B and S3).** `LegacyBoundaryTest` (plain JUnit source scan) fails if any class outside `legacy`, `config` and `migration` imports `com.workshop.loanservice.legacy`, so controllers, DTOs and the new `service`, `entity` and `repository` packages never touch legacy code. From S3 it also fails if `service.LoanService` calls `LegacyValueParser`, any `parse…` method or `replace(","`, which enforces Task 3's "No more string-to-type parsing in the service layer".

**Legacy-path guards (new tests, S0B and S1).** `LegacyAdapterDelegationTest` uses a Mockito mock of `LoanService` (Mockito is part of `spring-boot-starter-test`). For each method it checks that the call is passed through once, with the same arguments, and that the result object and any exception come back unchanged. `LegacyPathWiringTest` is a `@SpringBootTest` with `mode=legacy`. It checks that the active `LoanOperations` bean is the adapter and that the adapter holds the single `LoanService` bean. It also checks that the legacy repositories use the `legacy` EntityManagerFactory, whose data source URL is `legacydw`. After S0B passes, the adapter is added to the integrity manifest.

---

## 5. Package Structure

### 5.1 Package structure by stage: legacy, migration, final

**Legacy (today, `main`):**
```
com.workshop.loanservice
├── LoanServiceApplication.java
├── controller/    LoanController, BorrowerController        inject LoanService (concrete class)
├── dto/           LoanSummaryDto, BorrowerDto, PaymentDto
├── entity/        LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
├── repository/    Legacy*Repository (4)
└── service/       LoanService                                VARCHAR parsing and code expansion
resources: application.properties, schema-legacy.sql, data-legacy.sql
```

**Migration (transition, S0B to S5; `mode=migration` during the parallel run):**
```
com.workshop.loanservice
├── LoanServiceApplication.java                               unchanged
├── controller/                                               inject LoanOperations (type only)
├── dto/                                                      unchanged
├── service/
│   ├── LoanOperations                                        NEW interface
│   └── LoanService                                           NEW implementation on the typed schema (S3)
├── entity/        Borrower, LoanProduct, LoanAccount, Payment + 4 enums     NEW (S1)
├── repository/    BorrowerRepository, LoanProductRepository,                NEW (S1)
│                  LoanAccountRepository, PaymentRepository
├── config/        LoanServiceSelectionConfig, DataSourceConfig              NEW plumbing
├── legacy/                                                   MOVED in S0B (git mv), logic frozen (R2)
│   ├── entity/      LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
│   ├── repository/  Legacy*Repository (4)
│   ├── service/     LoanService (original), LegacyLoanServiceAdapter (NEW)
│   └── config/      LegacyDataSourceConfig (NEW)
└── migration/     NEW, REMOVABLE as one folder; nothing outside imports it
    ├── utility/      --migrate: runner, migration service, parsers, code mapper,   switch: app.migration.enabled
    │                 payment IDs, change log, reconciliation, backup
    ├── parallelrun/  MigrationLoanService, MigrationRoute, metrics, comparator     only in mode=migration
    └── admin/        controller, connector, filter, integrity checks
resources: + db/migration/V1__create_modern_tables.sql (Flyway, permanent), migration/ (migration.properties, sql/reconciliation.sql, admin.html)
```

**Final (production, `mode=modern`, after the documented S6 removal steps):**
```
com.workshop.loanservice
├── LoanServiceApplication.java
├── controller/                                               inject LoanOperations
├── dto/                                                      unchanged
├── service/       LoanOperations, LoanService                request path, no "modern" in any name
├── entity/, repository/                                      the only persistence on the request path
├── config/        LoanServiceSelectionConfig, DataSourceConfig
├── legacy/        entity/, repository/, service/, config/    @Deprecated; rollback (mode=legacy) and migration source
└── (migration/ deleted as one folder when the rollback window ends, notes 17.3; kept in this exercise)
resources: db/migration/V1__create_modern_tables.sql (+ later V2…), schema-legacy.sql, data-legacy.sql
```
"Modern" remains only in the migration-only code (`migration`, for example `MODERN_ONLY`) and in the transition setting `app.loan-service.mode=legacy|migration|modern`. That setting exists only while two implementations exist, and is deleted with `legacy` (S6, step 2).

**Package tree comparison (legacy → migration → final):**

| Path (under `com.workshop.loanservice`) | Legacy (today) | Migration (S0B to S5) | After cut-over (rollback window) |
|---|---|---|---|
| `LoanServiceApplication.java` | Present | Unchanged | Unchanged |
| `controller/LoanController`, `BorrowerController` | Inject `LoanService` | Inject `LoanOperations` (type only) | Inject `LoanOperations` |
| `dto/LoanSummaryDto`, `BorrowerDto`, `PaymentDto` | Present | Unchanged | Unchanged |
| `service/LoanService.java` | Original (VARCHAR parsing) | **New** implementation on the typed schema (S3) | Request path |
| `service/LoanOperations.java` | — | **New** interface (S0B) | Kept |
| `entity/` | `LegacyBorrower`, `LegacyLoanProduct`, `LegacyLoanAccount`, `LegacyPayment` | **New** `Borrower`, `LoanProduct`, `LoanAccount`, `Payment` + 4 enums (S1) | Request path |
| `repository/` | `Legacy*Repository` (4) | **New** `BorrowerRepository`, `LoanProductRepository`, `LoanAccountRepository`, `PaymentRepository` (S1) | Request path |
| `config/` | — | **New** `LoanServiceSelectionConfig`, `DataSourceConfig` | Kept |
| `legacy/entity/` | — | `Legacy*` entities **moved** here (S0B, logic frozen) | `@Deprecated`, migration source |
| `legacy/repository/` | — | `Legacy*Repository` **moved** here (S0B, logic frozen) | `@Deprecated`, migration source |
| `legacy/service/LoanService.java` | — | Original **moved** here (S0B, logic frozen) | `@Deprecated`, rollback (`mode=legacy`) |
| `legacy/service/LegacyLoanServiceAdapter.java` | — | **New** (S0B) | `@Deprecated`, rollback |
| `legacy/config/LegacyDataSourceConfig.java` | — | **New** (S1) | `@Deprecated`, migration source |
| `migration/` (`utility`, `parallelrun`, `admin`) | — | **New** (S2, S3B), one removable folder | Deleted in one step when the rollback window ends, just before legacy (notes 17.3; kept in this exercise) |
| `resources/schema-legacy.sql`, `data-legacy.sql` | Present | Unchanged | Unchanged (migration source) |
| `resources/db/migration/` (Flyway) | — | **New** (S1, `V1` from `modern_tables.sql`) | Kept; later schema changes are added as `V2…` |
| `resources/migration/` (`migration.properties`, `sql/reconciliation.sql`, `admin.html`) | — | **New** (S2, S3B) | Deleted with `migration` (a copy of the SQL script is archived in `docs/` first) |

**Package by stage:**

| Package | Legacy | Migration | After cut-over (rollback window) | Final target (fully cleaned up) |
|---|---|---|---|---|
| `controller`, `dto` | Present | Injected type only | Same as migration | Kept |
| `service` | `LoanService` (original), request path | `LoanOperations` and the new `LoanService` | New `LoanService` is the request path | Kept; `LoanOperations` may be folded into it |
| `entity`, `repository` | `Legacy*`, request path | New typed classes | Request path | Kept |
| `config` | — | New | Kept | Kept |
| `legacy` (`entity`, `repository`, `service`, `config`) | — (the files live in the packages above) | Original files moved here, logic frozen | `@Deprecated`, rollback and migration source | Deleted |
| `migration` (`utility`, `parallelrun`, `admin`) | — | New, switchable; `parallelrun` and `admin` only in `mode=migration` | Deleted in one step when the rollback window ends (notes 17.3) | — |

**Final target:** once the rollback window ends, `legacy/`, `migration/`, `resources/migration/`, `schema-legacy.sql`, `data-legacy.sql`, the `LEGACY` schema (archived first; KL9) and `app.loan-service.mode` are all removed, leaving one modern data source (see `03_FINAL_ARCHITECTURE.md`). **In this exercise nothing is deleted.** The code base ends at the migration stage with `mode=modern` set, so `migration` and `legacy` stay in the repository, unused on the request path. The Final and Later columns describe documented production steps.

### 5.2 Full file list (migration stage)

```
com.workshop.loanservice
├── LoanServiceApplication.java              (unchanged)
├── controller/                              CHANGED (S0B): inject LoanOperations (type only)
├── dto/                                     (unchanged)
├── service/
│   ├── LoanOperations.java                  NEW (S0B) interface used by controllers
│   └── LoanService.java                     NEW (S3) typed implementation; @Bean from LoanServiceSelectionConfig, no @Service
├── entity/                                  NEW (S1) Borrower, LoanProduct, LoanAccount, Payment,
│                                            BorrowerStatus, LoanStatus, PaymentType, PaymentStatus
├── repository/                              NEW (S1) BorrowerRepository, LoanProductRepository,
│                                            LoanAccountRepository, PaymentRepository
├── config/                                  NEW (S0B, S1)
│   ├── LoanServiceSelectionConfig.java      app.loan-service.mode (S0B, S3B)
│   └── DataSourceConfig.java                @Primary, spring.datasource.*
├── legacy/                                  MOVED (S0B, git mv); logic frozen (R2); @Deprecated in S5
│   ├── entity/      LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
│   ├── repository/  LegacyBorrowerRepository, LegacyLoanProductRepository,
│   │                LegacyLoanAccountRepository, LegacyPaymentRepository
│   ├── service/
│   │   ├── LoanService.java                 ORIGINAL (only package/import lines change)
│   │   └── LegacyLoanServiceAdapter.java    NEW (S0B) delegates to the original LoanService
│   └── config/
│       └── LegacyDataSourceConfig.java      NEW (S1) app.datasource.legacy.*
└── migration/                               NEW, REMOVABLE as one folder: nothing outside imports it (MigrationBoundaryTest); removal documented in S6, kept in this exercise
    ├── utility/                             NEW (S2) the --migrate utility; off with app.migration.enabled=false
    │   ├── LegacyToModernMigrationService.java
    │   ├── MigrationReport.java
    │   ├── MigrationReconciliation.java     integrity checks, shared with admin/
    │   ├── LegacyValueParser.java, LegacyCodeMapper.java
    │   ├── MigrationConfig.java             @ConditionalOnProperty(app.migration.enabled)
    │   ├── MigrationRunner.java             backup, migrate, check, report, exit 0/1
    │   ├── PaymentIdAssigner.java           payment_id kept; id derived or generated (DV1, DV2)
    │   ├── MigrationChangeLog.java          migration-changes.csv + MIGRATION_AUDIT
    │   ├── DatabaseBackupService.java       NEW (S2.0)
    │   └── BackupManifest.java              NEW (S2.0)
    ├── parallelrun/                         NEW (S3B) only in mode=migration
    │   ├── ParallelRunConfig.java           migration bean, conditional on mode=migration
    │   ├── MigrationLoanService.java        route, compare, timing
    │   ├── MigrationRoute.java              enum: 4 routes
    │   ├── MigrationRouteHolder.java        atomic live route
    │   └── ParallelRunComparator.java, ParallelRunMetrics.java
    └── admin/                               NEW (S3B) only in mode=migration with the switch enabled
        ├── MigrationAdminController.java    admin port only
        ├── IntegrityCheckRunner.java        integrity checks via MigrationReconciliation, one run at a time
        ├── AdminConnectorConfig.java        127.0.0.1:8081 connector
        └── AdminPortFilter.java             port, Origin and token checks

src/main/resources/
├── application.properties                   CHANGED (S1, S5)
├── schema-legacy.sql, data-legacy.sql       (unchanged)
├── db/migration/V1__create_modern_tables.sql  NEW (S1) Flyway, MODERN schema only; permanent, not part of the removable folder
└── migration/                               NEW, REMOVABLE with the package
    ├── migration.properties                 every migration-only setting; loaded by spring.config.import=optional:classpath:migration/migration.properties
    ├── sql/reconciliation.sql               NEW (S2.3) reconciliation queries, shared by the utility, admin checks and docs
    └── admin.html                           NEW (S3B) admin page

src/test/java/com/workshop/loanservice/
├── LoanServiceApplicationTests.java         (unchanged)
├── LegacyCodeIntegrityTest.java             NEW (S0B) normalized comparison with main (package/import/@Deprecated ignored)
├── LegacyBoundaryTest.java                  NEW (S0B, S3) no legacy imports outside legacy/config/migration; no parsing in service.LoanService
├── LegacyAdapterDelegationTest.java         NEW (S0B)
├── LegacyPathWiringTest.java                NEW (S0B, extended in S1)
├── SchemaConformanceTest.java               NEW (S1)
├── CheckConstraintTest.java                 NEW (S1) DV5: each CHECK rejects invalid and accepts every allowed value
├── MappingCoverageTest.java                 NEW (S2)
├── MigrationBoundaryTest.java               NEW (S2, tests added S5) no main or test code outside migration uses migration.*; no migration-only resource or property outside the migration folders
├── LegacyModeWithoutMigrationTest.java      NEW (S2) mode=legacy starts and replays exactly on a never-migrated database
├── migration/                               NEW (S2, S3B) removable with the package
│   ├── DiscrepancyGateIT.java               R3 go-live gate: zero MIGRATION_DISCREPANCY events
│   ├── CleanMigrationGateIT.java            R4 go-live gate: flawless --migrate run on the seed data
│   ├── DiscrepancyLoggingTest.java          one planted difference -> one ERROR; off -> none, still counted
│   ├── IntegrityCheckIT.java                checks pass, detect a planted mismatch, read-only, 409, 404
│   ├── MigrationRouteRuntimeIT.java         runtime switches, 400 on unknown value, 404 outside migration mode
│   ├── MigrationLoanServiceTest.java        routes, errors, comparison, timing
│   ├── AdminAccessIT.java                   admin on 8081 only; 404 on 8080; Origin and token checks
│   ├── perf/                                NEW (S4B, moved here in S5) PerfDataGenerator, SchemaPerformanceBenchmarkTest
│   └── regression/                          NEW (S5) ModernSeedFixtureIT (fixture = --migrate output), ModernPaymentOrderIT
├── regression/                              NEW (S0)  API golden harness
│   ├── ApiCase.java, ApiCaseCatalog.java
│   ├── GoldenStore.java, JsonPayloadComparator.java
│   ├── ComparisonReportWriter.java
│   └── ApiRegressionIT.java
├── PersistenceTest.java                     NEW (S1)
└── migration/                               NEW (S2)
    ├── LegacyValueParserTest.java, LegacyCodeMapperTest.java
    ├── LegacyToModernMigrationServiceTest.java
    └── MigrationEdgeCaseTest.java

src/test/resources/
├── application-test.properties              NEW (S0)  unique in-memory database names per test context
├── golden/api/<case>.body.json, <case>.meta.json   NEW (S0)  recorded once, never edited after
├── golden/allowed-differences.json          NEW (S3)
├── golden/data/expected-modern-rows.json    NEW (S2)  reviewed, independent expected values
├── golden/modern-seed-data.sql              NEW (S5)  migrated seed rows for ModernApiRegressionIT, checked by ModernSeedFixtureIT
└── migration/perf/legacy-indexes.sql        NEW (S4B, moved in S5) perf-only V2 indexes; schema-legacy.sql untouched

docs/
├── CHANGELOG.md                             updated in every story
├── stories/S0…S6-*.md                       one per story
├── test-reports/<NN-label>/                 summary.md, payloads, diffs, surefire XML
├── test-reports/perf/<tier>/                NEW (S4B) benchmark.md, benchmark.json, environment.txt
├── reconciliation.sql                       NEW (S2.3) published copy of sql/reconciliation.sql
├── reconciliation-compare.sql               NEW (S2.3) standalone legacy vs modern comparison (cross-schema joins)
└── DATA_SOURCE_MIGRATION_NOTES.md           NEW (S5, Task 5)
```

**Why the legacy code moves into `legacy` (ADR-18).**
- The final code has plain names (`service.LoanService`, `entity.Borrower`, `DataSourceConfig`) with no "modern" prefix or package, so nothing needs renaming after the migration.
- `legacy.*` is a sibling of `entity` and `repository`, not a sub-package, so each persistence unit scans only its own packages with no include or exclude filters.
- The move is a `git mv` with only `package` and `import` lines changed. `LegacyCodeIntegrityTest` proves the rest is identical to `main`, and the golden replay in `mode=legacy` proves the behaviour is identical.
- Retiring legacy later means deleting one package.

---

## 6. Important Architectural Decisions and Trade-offs

| ID | Decision | Alternatives considered | Why |
|---|---|---|---|
| ADR-01 | Use **two H2 data sources**, each with its own EntityManagerFactory, transaction manager and repository package | Put both schemas in one database behind one data source | Task 1 asks for a second data source. Separate units make it impossible to mix legacy and modern entities by accident, and they match a real cut-over between two systems. Cost: two config classes and explicit transaction manager names. |
| ADR-02 | **Superseded by ADR-18.** The earlier choice was to add modern code in new sibling packages (`modern.*`) and leave legacy files in place | — | Replaced so that the final code has plain names; the legacy files now move unchanged into `legacy.*` |
| ADR-03 | **Migration reads and writes with `JdbcTemplate`** (batched), with the conversion rules in plain Java (`LegacyValueParser`, `LegacyCodeMapper`, `PaymentIdAssigner`); entities and repositories serve the application only | (a) JPA repositories for reads and writes; (b) SQL `INSERT … SELECT` script; (c) Flyway | JPA can't set an explicit value on a generated `id` (needed for DV2), and loading large volumes of payments (production data) as entities is slow. The rules stay unit-testable Java. Matches the repository name "jdbc-normalization". Flyway would add a library the workshop doesn't ask for. Cost: the SQL column lists are maintained by hand, and `SchemaConformanceTest` and `MappingCoverageTest` guard them |
| ADR-04 | **Reject a bad row instead of guessing; roll back everything on a database error**; skip rows that already exist | Store defaults or partial rows; save points per row | In finance data, a guessed value is worse than a reported gap, and it would break "amounts match". One transaction keeps the database consistent. Cost: one unexpected database error stops the whole migration, which is the safe choice. |
| ADR-05 | **Add `payments.payment_id VARCHAR(20) UNIQUE NOT NULL`** to the modern schema to keep `PMT_SEQ_NBR`, and **derive `id` from its number where possible** (otherwise a generated number). Approved; DV1 and DV2 in section 9C | Return the surrogate `id` as `paymentId` | The API returns `paymentId:"PMT-2025120003"`. The target DDL has no column for it, but `column_mappings.md` allows "legacy ID stored if needed". Without the column the response would change. **This is the only change to the target DDL (approved, DV1).** Deriving `id` keeps the old and new keys visibly linked; the change log records every row where that isn't possible (DV2). |
| ADR-06 | Store **`property_type` as the label the API shows today** (`"Single Family Residence"`, `"Condominium"`, `"Multi-Family Residence"`, `"Townhouse"`; all fit in `VARCHAR(30)`) | Store `column_mappings.md`'s shorter `"Single Family"` and map it again in the service | The mapping doc says "SFR→Single Family, … etc.", but the API returns "Single Family Residence". Storing the API label keeps the response identical with no second mapping table. **Needs review approval.** Approved by the reviewer (Rakhitha) as DV4. Not the ideal design: a future improvement is to store a code and look up the label in code (KL7) |
| ADR-07 | **Return typed values as they are: amounts at their column scale (ID1) and payments sorted by the real date (ID2)**, as owner-approved intentional differences (section 9B) | (a) Reproduce the legacy presentation: `originalAmount` at scale 0 and the text sort order, which keeps the bytes identical but keeps a defect and adds special rules; (b) `stripTrailingZeros()` on every amount, which would turn `142567.90` into `142567.9` | Task 4 allows documented, justified differences with the same business meaning. ID1 changes only the decimals, not the value, and follows the target DDL. ID2 fixes wrong ordering across years. Both remove translation logic, as Task 3 asks. Cost: `originalAmount` shows `.00` in the golden comparison, which `allowed-differences.json` allows narrowly |
| ADR-08 | **Keep the existing error handling**: `RuntimeException` thrown and Spring's default error page, so not-found stays 500 | Add a `@ControllerAdvice` that returns 404 | This was a review rule, and it keeps the API identical. A 500 for "not found" is a known weakness. Approved by the reviewer (Rakhitha): keep 500 now, because clients may depend on the current status and body, and changing it could break them. Recorded as a future improvement (KL3, KL4), not done in this migration. |
| ADR-09 | **Run the migration as a separate utility: the same jar and main class with `--migrate`**, no web server, exit 0/1; the server never migrates. H2 becomes file-based so both processes see the same data | (a) Run it inside server start-up (`ApplicationRunner`); (b) a separate Maven module or jar | Task 2 asks for a "migration utility". A separate process keeps writes out of the serving process, gives a clear pass/fail exit code for automation, and makes every run a deliberate, logged event. Cost: an extra step before starting the server, and a file database instead of in-memory (tests stay in-memory) |
| ADR-10 | Use a **Jackson-based comparator in the test code** with categorized differences | JSONAssert only | Both are on the test classpath already (Jackson ships with Spring Web, JSONAssert with `spring-boot-starter-test`). JSONAssert compares numbers by value, which would hide scale changes. We want to *see* them and classify them (section 7.3). |
| ADR-11 | **Record the golden files once, at S0, and never re-record them** | Re-record after each story | The goldens are the "before" evidence. Re-recording would erase the regression signal. Any accepted difference goes into `allowed-differences.json` with a reason, and that file is reviewed. |
| ADR-13 | **Back up with H2's built-in `SCRIPT TO` / `RUNSCRIPT FROM`**, with a verified manifest, written to `./backups/<run>/` (ignored by git). The `--migrate` utility backs up before any write and exits with 1 if the backup fails; a restore runs through `--migrate --app.backup.restore-from=<dir>` | Copy the database files; custom CSV export; no backup | No new library, and it works the same for in-memory, file and server H2 databases. The output is readable SQL that can be reviewed. The manifest makes a restore checkable. Cost: one more utility step and backup files on disk. Approved by the reviewer (Rakhitha) |
| ADR-14 | **Put the abstraction at service level: a `LoanOperations` interface with legacy, modern and migration implementations.** The original `LoanService` is frozen and reached through a delegating adapter | (a) An `AbstractLoanService` base class; (b) `LoanService implements LoanOperations` (a one-line change); (c) an `ILoanService` name; (d) a data-access gateway under the service (the previous draft) | Keeps the legacy logic unchanged, so the S0 baseline stays valid and `mode=legacy` is a trustworthy rollback (Rakhitha's proposal). An interface beats an abstract class here: there is no shared state or code, and extending a base class would force a change to `LoanService`. The adapter beats (b) because the legacy file stays identical apart from its package line (ADR-18), and the integrity test proves it. `LoanOperations` follows the Java and Spring naming style (`JdbcOperations`), where an `I` prefix isn't used. (d) would rewrite the internals of `LoanService`. Cost: conversion rules now exist twice, legacy in `LoanService` and modern in `service.LoanService`. The golden files and the parallel run check that the two match. |
| ADR-15 | **The implementation is chosen at startup by `app.loan-service.mode`. In `migration` mode the route is a single enum, `MigrationRoute` (`LEGACY_ONLY`, `MODERN_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`), set in `application.properties` and changeable at runtime** through `MigrationAdminController` (registered only in that mode, off by default). Each request reads the route once. Calls run one after the other on the request thread | (a) Three independent toggles, which allow inconsistent combinations that must be validated; (b) read the route only at startup, which doesn't meet the bonus requirement to switch at runtime; (c) make `MigrationLoanService` the only bean in every mode, which takes away the clean `mode=modern` class choice; (d) Actuator `/refresh` with Spring Cloud, which adds libraries; (e) a JMX MBean, which is harder to demo and automate | Rakhitha's design. Four named routes make invalid states impossible, in the properties file and through the controller, and they read like the cutover plan. The class choice stays a simple, auditable property, and runtime switching exists only where it's needed. No new libraries. Cost: after the final switch to `mode=modern`, rollback needs a restart. You can stay in migration mode on `MODERN_ONLY` until you're confident |
| ADR-16 | **The parallel run and its admin switch are a removable part of the `migration` package (`migration.parallelrun`, `migration.admin`) reached only on a loopback admin port, with no Spring Security.** Dependencies point inward only, and a test enforces it | (a) Mix the classes into `service` and `controller`, which is hard to remove cleanly; (b) Spring Security on `/admin/**`, which adds a library and changes response headers on `/api/**` (R1 risk); (c) Actuator management port, which adds a library | The module isn't wanted in production, so removing it should only mean deleting files, and that's checked by a test and a rehearsal. A loopback port and the `Origin` and token checks keep it away from users with no new dependency. Cost: a second connector and a small filter, both removed with the module (steps documented in S6) |
| ADR-17 | **Benchmark on a generated, seeded dataset: legacy-format rows only, moved to modern by the same migration code, three schema variants, test-only, run on demand and only after all accuracy tests pass** | (a) Benchmark on the seed data, which is too small to measure anything; (b) generate the legacy and modern data separately, which risks different data on each side; (c) JMH, which adds a library (ADR-12) | Both sides hold the same data, the migration is tested at scale, and V2 separates the index effect from the type effect, so the result is honest. Cost: the numbers depend on the machine and on in-memory H2, so the comparison is relative, not a production capacity figure |
| ADR-18 | **Move the original classes unchanged into `legacy.*` and give the new code the plain names** (`service.LoanService`, `entity.*`, `repository.*`, `config.DataSourceConfig`) | (a) New code in a `modern` package, legacy left in place (the previous draft); (b) rename the new class (`DefaultLoanService`, `ModernLoanService`) | The final code has no transition names, and Task 3's "update `LoanService.java`" is met literally. Cost: the move changes the `package` and `import` lines of frozen files, so the byte-level hash check becomes a normalized comparison with `main` (`LegacyCodeIntegrityTest`). The golden replay in `mode=legacy` straight after the move proves it is transparent. Two classes share the simple name `LoanService`; the new one has no `@Service` and is created as a named `@Bean`, and other code uses `LoanOperations` |
| ADR-19 | **One H2 database (`loandb`) with two schemas, `LEGACY` and `MODERN`, reached through two data sources** (assumption AS1, sections 1B and 4.3) | (a) Two separate databases, with H2 `CREATE LINKED TABLE` for the SQL comparison: more isolated, but H2-specific and fiddlier. (b) One data source for both: fails Task 1's "second data source" | Task 1 requires a second *data source*; Task 2 ("script") and bonus B2 ("Write SQL queries that compare legacy vs. modern data") need SQL that reads both sides, which plain SQL can't do across two H2 databases. One database with two schemas meets both: plain cross-schema SQL, two data sources |
| ADR-20 | **Flyway manages the `MODERN` schema; the legacy seed scripts keep creating `LEGACY`; the data migration stays the Java `--migrate` utility** (full reasoning in section 1C) | (a) Plain `schema.sql` with our own run-once initializer. (b) Flyway Java migration that also copies the data. (c) Flyway for both schemas | (a) is custom code that does Flyway's job without versioning. (b) would migrate inside server start-up, against ADR-09. (c) would change how legacy is created (R2). Approved by the reviewer (Rakhitha) |
| ADR-12 | **No new dependencies, except Flyway (ADR-20, approved).** Use JUnit 5, Spring Boot Test, `TestRestTemplate`, Jackson and Surefire, which the project already has | Testcontainers, REST Assured, JMH | Review rule: use existing technologies. The only addition is `@Transactional`, `@EntityGraph` and similar annotations from libraries already on the classpath. |

---

## 7. Testing Strategy

### 7.1 Goals
1. **Prove nothing broke.** Every endpoint returns the same status, content type and payload as before the migration. Under R1, the expected result is no differences at all.
2. **Prove the data is correct,** including columns the API never shows (date of birth, income, escrow, LTV and so on).
3. **Keep evidence.** Before and after reports, with payloads, are committed so they can be reviewed.

### 7.2 Test layers
| Layer | What | Tools | Story |
|---|---|---|---|
| Characterization / API regression | Every endpoint case over real HTTP, compared with the golden files | `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `TestRestTemplate` | S0, then every story |
| Unit | `LegacyValueParser`, `LegacyCodeMapper`, `service.LoanService` enum-to-label and date mapping, `ParallelRunComparator`, `MigrationRoute` call plans and enum binding, and `MigrationLoanService` with stub implementations (routing, errors on the other side ignored, response-side errors passed through, timing recorded) | JUnit 5 (+ `@ParameterizedTest`) | S0B, S2, S3, S3B |
| Frozen legacy | SHA-256 of `LoanService`, the `Legacy*` classes, the legacy SQL files (and, from S0B, the adapter and `LoanOperations`) equals the manifest | JUnit 5 | S0B onwards |
| Legacy path | The adapter only delegates (`LegacyAdapterDelegationTest`); in `mode=legacy` the context wires the adapter, the single `LoanService` and the `LEGACY`-schema repositories (`LegacyPathWiringTest`) | JUnit 5 + Mockito; `@SpringBootTest` | S0B, S1 |
| Specification conformance | Flyway `V1` equals `modern_tables.sql` apart from M1 and M3; foreign keys and the 6 indexes exist; every column in `column_mappings.md` is covered by the expected-rows file (section 3.5) | JUnit 5 + `JdbcTemplate` | S1, S2 |
| Parallel run | Migration mode on seed data: zero mismatches; metrics correct; golden regression run for **each mode and every `MigrationRoute`** (S3B stages 1 to 5); runtime route switches with no restart; the route controller is missing outside migration mode | `@SpringBootTest` with one profile per stage | S3B |
| Discrepancy logging and the go-live gate (R3) | `DiscrepancyGateIT`: full golden regression in both `BOTH_*` routes with zero `MIGRATION_DISCREPANCY` events. `DiscrepancyLoggingTest`: a test stub of the modern side returns one changed field, which gives exactly one `ERROR` event with the right path and category. With checks off there is no comparison, no event and no count, but timings are still recorded. An ID1 or ID2 difference gives an `INFO` event and an `approvedDifferences` count, not an `ERROR`. An exception on the other side is logged as an outcome mismatch | JUnit 5, Logback `ListAppender` | S3B |
| Admin access and removability | `AdminAccessIT`: `/admin/**` works only on `127.0.0.1:8081`, returns 404 on 8080 and in `legacy`/`modern` modes, and a `POST` without a matching `Origin` or token is rejected. `MigrationBoundaryTest`: no imports into `migration`. S5 removal check: the suite passes with the package deleted | JUnit 5, `TestRestTemplate` on both ports | S3B, S5 |
| Integrity checks | `IntegrityCheckIT`: on clean migrated data I1 to I11 and DQ1 all pass. After a test-only change to one modern row, the right check fails and lists that ID. A run leaves row counts and totals unchanged. A second run while one is in progress gets 409. On port 8080 or outside migration mode it returns 404 | JUnit 5, `TestRestTemplate` | S3B |
| Performance (on demand) | `SchemaPerformanceBenchmarkTest` on generated data, variants V1 to V3 (section 7.8) | JUnit 5 with `@Tag("performance")`, Maven `performance` profile | S4B |
| Persistence | Modern entities match the Flyway schema (Hibernate `validate`), repository finders and their sort order, relationship loading | `@SpringBootTest` with the modern unit | S1 |
| Backup and restore | Backup, then change the modern tables, then restore: counts, totals and hashes match the manifest. A backup failure means no migration. A reconciliation mismatch is rolled back. Legacy is unchanged after a run | `@SpringBootTest` + `JdbcTemplate`, with a temporary `app.backup.dir` | S2.0 |
| Migration | Row counts 5/5/5/10, foreign key resolution, **every field compared with a reviewed expected file**, reconciliation, re-run inserts nothing, edge cases | `@SpringBootTest` + `JdbcTemplate` to add bad legacy rows | S2 |
| Smoke | Application context starts (existing test) | existing | all |

**Why real HTTP (`RANDOM_PORT`) and not MockMvc.** With MockMvc, the `RuntimeException` reaches the test directly and the error body from `BasicErrorController` is never produced. Real HTTP captures exactly what a client receives today, including the 500 body.

### 7.3 API regression harness

**Case catalog (`ApiCaseCatalog`), 20 cases:**

| Group | Cases |
|---|---|
| Loans | `GET /api/loans`; `GET /api/loans/{id}` for all 5 seed loans; `GET /api/loans/LN-DOES-NOT-EXIST` (500) |
| Borrowers | `GET /api/borrowers`; `GET /api/borrowers/{id}` for all 5 seed borrowers; `GET /api/borrowers/B-DOES-NOT-EXIST` (500) |
| Payments | `GET /api/loans/{id}/payments` for all 5 loans; `GET /api/loans/LN-DOES-NOT-EXIST/payments` (200 `[]`) |

**Recording (S0 only).** Run `./mvnw test -Dtest=ApiRegressionIT -Dgolden.mode=record`. For each case it writes:
- `golden/api/<case>.body.json`: the **exact response body as received**. It is not parsed and reformatted, so number scale and field order are kept.
- `golden/api/<case>.meta.json`: method, path, status, `Content-Type`, the date and the source commit SHA.

**Comparing (default mode).** For each case, `JsonPayloadComparator`:
1. checks the status and `Content-Type`;
2. parses both bodies with Jackson's `BigDecimal` number handling, walks both trees and records each difference with its JSON path in one of these categories:

| Category | Meaning | Allowed? |
|---|---|---|
| `MISSING_FIELD` / `EXTRA_FIELD` | Response shape changed | Never |
| `ORDER_CHANGED` | Array order differs | Never |
| `VALUE_CHANGED` | Different value (including `null` vs value) | Never |
| `TYPE_CHANGED` | For example string vs number | Never |
| `NUMERIC_SCALE_ONLY` | Same value, different decimal scale (`285000` vs `285000.00`) | Only for the paths approved under ID1 in `allowed-differences.json` |
| `VOLATILE_IGNORED` | `$.timestamp` in error bodies | Always ignored (masked) |

**Strictness per story:**
- `-Dgolden.strict=exact` (S1, S2): **any** difference fails, apart from masked volatile fields. This proves that adding the modern side changed nothing.
- `-Dgolden.strict=approved`: **the mode used from S3 on.** It's exact, except for the entries in `allowed-differences.json`, which holds only ID1 and ID2 (section 9B). Any other entry needs the owner's explicit approval. `mode=legacy` always runs in `exact` mode.

**Report (`ComparisonReportWriter`).** Every run writes `target/api-comparison/<label>/`:
```
summary.md           table: case | status | result (IDENTICAL / APPROVED_DIFF / FAILED) | difference count
actual/<case>.json   the payload received in this run
diff/<case>.md       expected vs actual (pretty-printed) and each difference with its path and category
```
The label is set with `-Dcomparison.label=03-after-s3-rewire`.

### 7.4 Saving the before and after test reports
After each story (S0, S1, S2, S3, S5):
1. Run `./mvnw clean verify -Dcomparison.label=<NN-story>`. The reports (payloads, diffs, summaries) are written under `target/api-comparison/<NN-story>*/` and are **not committed**: any unapproved difference fails the build, and the reports can be regenerated at any time.
2. Record the test result (counts and failures) in the story.
3. **Committed comparison inputs only:** the S0 baseline in `docs/test-reports/00-baseline/`, the golden files and `allowed-differences.json`. S4 also commits one short final summary, `docs/test-reports/04-final/README.md`: the 20 cases in every mode and the approved differences, without payloads.
4. **S2 and S5 only:** run `java -jar target/loan-service.jar --migrate` on a fresh `./data/db/` with the seed data. Commit its report, change log, `migration.log` and backup manifest to `docs/test-reports/02-migration/` (S2) or `docs/test-reports/05-final/migration/` (S5).

So `docs/test-reports/00-baseline/` holds the "before" report, and every build regenerates the "after" reports against it. Per-story report folders were committed up to S3B and removed in S4 to keep reviews small.

### 7.5 Data-level validation (columns the API doesn't show)
- **`golden/data/expected-modern-rows.json`** holds the expected modern value of **every column for all 25 seed rows**. It is written by hand from `column_mappings.md` and reviewed in S2. Example: `B-10001.annualIncome = 92500.00`, `dateOfBirth = 1978-03-15`.
- The migration test compares the database contents with this file. We don't use the parser itself to produce the expected values, because then a parser bug would go undetected.
- Reconciliation checks: legacy count minus rejected minus duplicates equals the modern count; amount sums are equal per column; there are no orphaned foreign keys; and each loan's copied legacy borrower name equals the name of the linked borrower.

### 7.6 Edge cases that need their own test rows
The seed data doesn't cover these, so tests insert legacy rows with `JdbcTemplate`, each in its own test context:
- dates that are malformed or impossible (`02/30/2024`) or blank;
- amounts with commas, blank, `N/A`, too many decimals, or too large;
- unknown or `null` status codes;
- a loan whose borrower or product doesn't exist (orphan);
- duplicate natural keys; a padded key such as `' B-10001'` is its own record, kept as stored (C16);
- a child row whose parent was rejected;
- every amount at its column scale, for example `originalAmount` = `285000.00` (ID1);
- payments in different years: legacy lists `12/01/2025` before `01/15/2026`, modern lists them by real date, newest first (ID2). The seed data doesn't cover this case.

### 7.7 Test isolation
- **Tests stay in memory.** The application uses a file database (section 4.3), but the test profile overrides both URLs with `jdbc:h2:mem:`, so tests never touch `./data/db/`. Tests that need migrated data run the `--migrate` utility in-process first.
- **Problem.** The in-memory databases are named and use `DB_CLOSE_DELAY=-1`, so different Spring test contexts in the same JVM would **share one database**. The second context's `CREATE TABLE` would then fail, or tests that add rows would affect each other.
- **Fix.** Use `application-test.properties` with `@ActiveProfiles("test")`, where each context gets its own database name. Both data sources must share **one** generated name, so a shared test base class sets it once per context with `@DynamicPropertySource`, for example `loandb-<uuid>`. `${random.uuid}` can't be used, because it would give the two URLs different names.
- **Pitfall to avoid.** A file named `src/test/resources/application.properties` would *replace* the main one completely, so we use a profile-specific file instead.

---

### 7.8 Performance benchmark dataset (B3)

**Why the seed data isn't enough.** It has 5 borrowers, 5 products, 5 loans and 10 payments. At that size every table fits in a few memory pages, so indexes and column types make no measurable difference. JVM, Hibernate and HTTP overhead would swamp any schema effect, and the result would be noise.

**Approach: generate legacy data only, and migrate it with the same migration code.** There is one data generator, for the legacy schema only. The modern data always comes from the real migration utility, so there is no second generator to keep in step and no risk that the two sides hold different data. It is test-only and never touches the seed data, the golden files or the frozen legacy files (R2).

**Accuracy before performance.** Performance is measured only on data that has been proven correct:
1. The full accuracy suite passes first: the golden API regression, migration validation, integrity checks and the R3 discrepancy gate.
2. Then the generated data is checked too: P3 below, including integrity checks I1 to I11 and DQ1 on the generated data.
3. Only then is anything timed.

A failure at either step stops the run before any timing.

| Step | What | Why |
|---|---|---|
| P1. Generate legacy rows | `PerfDataGenerator` (test code) writes rows into the **legacy schema in its legacy format**: VARCHAR values, `MM/DD/YYYY` dates, amounts with commas, short codes. It uses a fixed random seed. The mix is realistic: about 3% blank optional fields, varied statuses, and payment dates across several years | Same seed, same data, so runs can be repeated and compared |
| P2. Migrate with the real utility | Runs the same `LegacyToModernMigrationService`, value parsers, code mapper and `MigrationReconciliation` (S2) to fill the modern schema from those rows. **There is no separate modern generator** | Both sides hold **the same logical data**, so the comparison is fair and no second generator can drift. It also tests the migration at scale (time, memory, reconciliation) |
| P3. Verify before measuring | Integrity checks I1 to I11 and DQ1 (shared `sql/reconciliation.sql`): zero rejected rows (R4 test-data rule; the generator must produce only valid legacy rows), and a sample of DTOs from both sides that match with zero `MIGRATION_DISCREPANCY` events | Speed means nothing if the answers differ. A failure stops the run before any timing |
| P4. Measure | `SchemaPerformanceBenchmarkTest` measures timings (below) | — |

**Size tiers** (`app.perf.scale`):

| Tier | Borrowers | Products | Loans | Payments | Use |
|---|---|---|---|---|---|
| `small` (default) | 1,000 | 20 | 2,000 | 24,000 | Reported figures. 12 monthly payments per loan, with start months spread so most loans cross a year boundary (exercises ID2). Runs in a few minutes on a laptop with the default heap |
| `medium` | 5,000 | 50 | 10,000 | 120,000 | Optional, on demand only: a second point to show how timings grow with size |

The tiers are deliberately small: this is a test assignment, and the benchmark only has to show the **relative** effect of types and indexes, not production capacity (approved by Rakhitha). Payments are the largest table, so they are kept to 12 per loan. Even at `small`, a payment lookup without an index scans 24,000 rows, enough to show the index effect clearly.

**Isolation.** The perf run uses its own Spring profile, `perf`, with its own H2 database (`loandb_perf`, both schemas). The test is tagged `@Tag("performance")` and excluded from the default build. It runs only with `./mvnw verify -Pperformance`, so the normal build stays fast. That profile adds a **second Surefire execution** for the `performance` group in `pom.xml`, after the default one. Maven stops at the first failing execution, so the benchmark never runs unless the whole accuracy suite has passed. No new library is needed (ADR-12).

**Separating the type effect from the index effect.** The legacy schema has only primary keys. There are no indexes on `CDW_PMT_HIST.LN_ACCT_NBR`, `CDW_LN_ACCT.BORR_ID` or the status columns, while the modern schema has 6 indexes. So a straight comparison mixes the two causes, and the benchmark runs three variants:

| Variant | Schema | What it shows |
|---|---|---|
| V1 Legacy as is | `schema-legacy.sql`, unchanged | Today's real performance |
| V2 Legacy + equivalent indexes | V1 plus a **perf-only** `migration/perf/legacy-indexes.sql` in test resources, matching the modern indexes on the legacy columns | How much comes from indexing alone. The frozen `schema-legacy.sql` isn't touched |
| V3 Modern | Flyway `db/migration/V1__create_modern_tables.sql` | Typed columns, foreign keys and indexes together |

So V1 against V3 is the headline result, and V2 against V3 is the effect of the types alone.

**What is measured.**

| Group | Operations | Level |
|---|---|---|
| Q1 API operations | The 5 `LoanOperations` methods. `getAllLoans` and `getAllBorrowers` are measured on the `small` tier only, because at larger sizes a full list measures JSON size, not the schema | Service (`LegacyLoanServiceAdapter` vs `service.LoanService`) |
| Q2 Key lookups | Loan by number, payments by loan, loans by borrower | Repository |
| Q3 Typed queries (shows the schema benefit) | Payments in a date range; sum of amounts by loan status; loans with `delinquency_days > 30`; borrowers by status. On legacy these need Java-side parsing or text comparison (for example, text dates sort wrongly across years, ID2) | `JdbcTemplate` SQL, with the legacy equivalent written as it would have to be |
| Q4 Storage and load | Database size per schema (H2 `INFORMATION_SCHEMA` / file size), and migration time and rows per second for the tier | — |

**Method.** Each operation gets 5 warm-up runs, then 30 measured runs. The order alternates between legacy first and modern first. IDs come from a fixed random sample, so caching doesn't favour one side. Timings use `System.nanoTime`, and the report shows the median, p95 and max. The JVM version, heap size, CPU and tier are recorded, because the absolute numbers depend on the machine; the comparison is meant to be relative.

**Before production: realistic performance tests (recommended, not run in this exercise).** The H2 benchmark can't predict production behaviour. Before go-live, on production-like infrastructure and the production database engine:
- **Migration volume test:** run `--migrate` on a full-size masked copy of production (part of the R4 rehearsals) and record duration, memory and database load. It must fit in the cut-over window.
- **Backup and restore timing:** back up and restore at production size and confirm both fit the recovery-time target.
- **Load test:** replay a realistic mix of API calls at peak concurrency against `mode=legacy` and `mode=modern`, for example with Gatling or JMeter, and compare response times and error rates.
- **Parallel-run soak test:** run `mode=migration` with the discrepancy check on for several hours at realistic load. The dual read roughly doubles database reads, so confirm its overhead is acceptable.
- **Index check:** confirm the 6 modern indexes match the real query patterns, using the production database's query plans.

**Output.** `docs/test-reports/perf/<tier>/benchmark.md` (a table per group with V1, V2, V3 and the speed-up), `benchmark.json` (raw figures) and `environment.txt`. The write-up goes into `DATA_SOURCE_MIGRATION_NOTES.md` (S5).

**Relation to `ParallelRunMetrics`.** Those timings come from real traffic on the seed data during migration mode, and only show that the overhead is acceptable. The scale comparison comes from this benchmark.

### 7.9 Pre-check on the seed data (done during planning)

A planning script, now committed as `docs/seed-precheck/analyze_seed.py` with its output in `docs/seed-precheck/output.txt`, applied every planned rule to the unchanged `data-legacy.sql`: strict `MM/dd/yyyy` dates, amounts with commas and the modern precision and scale, integers, the code lists (DV5), the modern lengths and `NOT NULL` columns, duplicate natural keys, missing references, copied borrower names (D4) and the payment ID rule (DV2).

- **Migration result:** no rejected rows, no `TRIMMED`, `BLANK_TO_NULL` or `KEPT_AS_STORED` changes, no duplicates, no missing references, and the copied names match. I1 is 5/5/5/10. All 10 payment IDs are derivable; the payment identity must restart at `2025120006` (I9).
- **ID1:** only `originalAmount` changes scale, on all 5 loans (`285000` becomes `285000.00`). Every other API amount already has 2 decimals, and the interest rate has 3.
- **ID2:** no order difference on the seed data. The payments run from 11/01/2025 to 12/15/2025, within one year, and no loan has two payments on the same date.
- **Data-quality findings in the source (not migration errors, copied as is):**
  - `PMT-2025120001` and `PMT-2025110001`: principal + interest + escrow = 1,887.02, but the total is 1,487.02 (400.00 apart);
  - `PMT-2025110003`: the 47.50 late fee isn't included in the 1,077.05 total;
  - every `BORR_SSN_LST4` equals the last 4 digits of the borrower's phone number (a dropped column, but it suggests synthetic or unreliable data).

  - `PMT-2025120003` and `PMT-2025110003`: received after the payment date (DQ-P3); `LN-2018-00089`: 15 delinquency days while active (DQ-L1). Both are plausible business cases, recorded for review.

  The migration does not correct financial data; such findings are reported, not fixed. These findings are the **data-quality baseline** that S5 copies into the notes. DQ1 proves the migration adds none, and `CleanMigrationGateIT` accepts `DATA_QUALITY` lines only if they match this baseline exactly.

## 8. Implementation Roadmap

### 8.1 Stories and dependencies
S0 prepares for Task 4, but Task 4's "before" capture only works if it happens **before** any code changes. That is why it comes first. Task 4 itself (S4) then completes the harness and adds the documented differences.

```mermaid
flowchart TD
    S0["S0 Baseline harness + golden capture<br/>(prep for Task 4)"]
    S0B["S0B LoanOperations interface + legacy adapter<br/>(prep for Task 3)"]
    S1a["S1.1 Modern schema + payment_id column (DV1)"]
    S1b["S1.2 Two data sources"]
    S1c["S1.3 Modern entities + enums"]
    S1d["S1.4 Modern repositories"]
    S2z["S2.0 Backup, restore + manifest"]
    S2a["S2.1 Value parser + code mapper"]
    S2b["S2.2 Migration service + report"]
    S2c["S2.3 Reconciliation + --migrate utility + change log"]
    S2d["S2.4 Edge cases + expected data file"]
    S3["S3 service.LoanService (new)"]
    S3B["S3B MigrationLoanService: route enum, compare, timing, cutover"]
    S4["S4 Final regression + allowed differences"]
    S4B["S4B Perf dataset + benchmark (B3)"]
    S5["S5 Docs, config, legacy deprecation, removal check"]
    S6["S6 Document production removal + retention (not executed)"]
    B["Bonus: dual-read flag, reconciliation SQL, benchmark"]
    S0 --> S0B
    S0B --> S3
    S0 --> S1b
    S1a --> S1b --> S1c --> S1d
    S1d --> S2b
    S1b --> S2z --> S2b
    S2a --> S2b --> S2c --> S2d
    S2c --> S3
    S0 --> S3
    S3 --> S3B --> S4
    S5 --> S6
    S4 --> S4B --> S5
    S5 --> B
```

### 8.2 Story details
Each story is one `feature/rakhitha/<topic>` branch, gets one `docs/CHANGELOG.md` entry and one `docs/stories/<id>.md` file, and is fast-forwarded into `rakhitha/main` once its tests pass.

**S0: Baseline characterization (prep for Task 4).** Branch `feature/rakhitha/s0-api-baseline`.
- *As a* developer, *I want* every current API response recorded, *so that* I can prove later that the migration didn't change any of them.
- Work: write the test-only harness from section 7.3 and the test profile from section 7.7; record the 20 golden cases; save `docs/test-reports/00-baseline/`, including the legacy data snapshot `legacy-data.sql` and its manifest (section 4.7).
- Acceptance:
  - no production code changes;
  - all 20 cases recorded, including two 500 responses and one `[]`;
  - running in compare mode right after recording passes in `exact` mode;
  - running twice gives identical results, which shows the order is stable.

**S0B: Service interface and implementation selection (prep for Task 3).** Branch `feature/rakhitha/s0b-service-interface`. Depends on S0.
- *As a* developer, *I want* the controllers to depend on a `LoanOperations` interface, with the implementation chosen by configuration, *so that* new implementations can be added and switched without touching the original `LoanService`.
- Work:
  - `git mv` of the original `entity/Legacy*`, `repository/Legacy*Repository` and `service/LoanService` into `legacy.{entity,repository,service}` (only `package` and `import` lines change);
  - `LoanOperations` and `legacy.service.LegacyLoanServiceAdapter`;
  - `LoanServiceSelectionConfig`, with only `mode=legacy` available at this stage;
  - controllers changed to inject the interface (type change only);
  - `LegacyCodeIntegrityTest`, `LegacyBoundaryTest`, `LegacyAdapterDelegationTest`, `LegacyPathWiringTest`.
- Acceptance:
  - **API regression passes in `exact` mode;**
  - the delegation and wiring tests pass, then the adapter is added to the integrity manifest;
  - `git diff -M main` shows the legacy files as renames whose only changed lines are `package` and `import`;
  - `LegacyCodeIntegrityTest` and `LegacyBoundaryTest` pass;
  - an unknown mode fails startup.

**S1: Modern schema, entities, repositories and second data source (Task 1).** Branch `feature/rakhitha/s1-modern-persistence`.
- S1.1: add the `flyway-core` dependency (version managed by Spring Boot 3.2.3) and create Flyway `db/migration/V1__create_modern_tables.sql` from `modern_tables.sql`: all 4 tables, 3 foreign keys, defaults and the 6 indexes, plus M1 `payments.payment_id` (DV1) and the M3 CHECK constraints (DV5). `CheckConstraintTest` inserts one invalid value per constrained column and expects each insert to fail, and inserts every allowed value and expects success. Update `data/modern-schema/modern_tables.sql` to match, so the target documentation stays accurate. Add `SchemaConformanceTest` and `FlywaySchemaTest` (section 1C).
- S1.2: `legacy.config.LegacyDataSourceConfig` (`app.datasource.legacy.*`) and `config.DataSourceConfig` (`spring.datasource.*`, `@Primary`). The legacy unit keeps serving the API.
- S1.3: entities and enums as described in section 3.3.
- S1.4: repositories with the finders S2 and S3 need: `findByExternalId`, `findByAccountNumber`, the borrower's loans and payments by loan, each loading related rows in the same query. Payments by loan are sorted `payment_date DESC, external_id DESC` in the query (ID2).
- S1.5: extend `LegacyPathWiringTest` to the new legacy configuration class; it must still bind the legacy repositories to the `LEGACY` schema.
- Acceptance:
  - Hibernate `validate` passes;
  - persistence tests pass;
  - **API regression passes in `exact` mode;**
  - Task 1 success criteria are met (proper types, relationships annotated, repositories wired).

**S2: Data migration (Task 2).** Branch `feature/rakhitha/s2-migration`.
- S2.0: `DatabaseBackupService`, `BackupManifest`, the `app.backup.*` properties and the restore path (section 4.7), with tests. This comes first because nothing is allowed to write data without a backup.
- S2.1: add the migration's strict rules (reject instead of default) in `LegacyValueParser` and `LegacyCodeMapper`, unit tests first. These are new migration-only classes; the legacy `LoanService` helpers stay untouched.
- S2.2: `LegacyToModernMigrationService` and `MigrationReport`. Apply rules C1 to C11 from section 3.5: write every column explicitly, and reject `NOT NULL`, length and unique violations with a reason. Add `MappingCoverageTest`.
- S2.3: `MigrationReconciliation` (queries in `sql/reconciliation.sql`), `MigrationRunner` as the `--migrate` utility (exit 0/1), `PaymentIdAssigner` and `MigrationChangeLog` (section 4.4).
- S2.3 also: the file-based database, the run-once legacy seed initialiser (section 4.3), the utility's schema-version check (section 1C), `MigrationConfig` (off in the server), the `--migrate` switch in `LoanServiceApplication.main`, the empty-`MODERN` server start-up check and `MigrationBoundaryTest`.
- S2.4: `expected-modern-rows.json` and the edge-case tests from section 7.6.
- Acceptance:
  - 5/5/5/10 rows migrated, with every field equal to the expected file;
  - reconciliation reports no mismatches;
  - a second run inserts nothing;
  - the utility exits with 0, and with 1 on a planted failure;
  - all 10 payment IDs are derived, and the non-numeric and collision cases get generated IDs with `ID_GENERATED` lines;
  - every planted data change appears in `migration-changes.csv`, `LegacyModeWithoutMigrationTest` passes (legacy mode on a never-migrated database, golden replay exact), and the seed run's `migration-report.json`, `migration-changes.csv`, `migration.log` and backup manifest are **committed** to `docs/test-reports/02-migration/`;
  - a verified backup is written before every run, and the restore test passes;
  - all edge cases are rejected with reasons;
  - **`CleanMigrationGateIT` (R4):** the run on the unmodified seed data has no errors, no rejected or skipped rows, and no change-log lines apart from the summary counts and the `DATA_QUALITY` lines that exactly match the seed baseline (DQ1); the report states that this certifies the provided data only;
  - **API regression passes in `exact` mode** (legacy still serves).

**S3: Modern loan service (Task 3).** Branch `feature/rakhitha/s3-modern-service`. Depends on S0B, S1 and S2.
- *As a* developer, *I want* a `LoanOperations` implementation that reads the modern repositories, *so that* the API can be served from the normalized schema with the same contract.
- Work: the new `service.LoanService` (section 4.5), plus unit tests for the enum-to-label and date mapping, and the parsing check in `LegacyBoundaryTest`.
- Acceptance:
  - with `mode=modern`, API regression passes in **`approved` mode**: exact except the ID1 and ID2 rules (R1, section 9B);
  - the original `LoanService` is unchanged (`LegacyCodeIntegrityTest`), and `LegacyBoundaryTest` passes, including the no-parsing check;
  - the modern-mode report is generated under `target/api-comparison/` (section 7.4).

**S3B: Migration loan service, parallel run and cutover (prep for Task 4, and B3).** Branch `feature/rakhitha/s3b-parallel-run`. Depends on S3.
- *As an* operator, *I want* to run old and new side by side, choosing one of four routes, *so that* I can compare results and performance before cutting over, and roll back by configuration.
- Work:
  - `MigrationLoanService`, `ParallelRunComparator`, `ParallelRunMetrics`;
  - the `migration` mode and `app.loan-service.migration.route` in `LoanServiceSelectionConfig`;
  - the removable `migration.parallelrun` and `migration.admin` packages: `MigrationRoute`, `MigrationRouteHolder`, `MigrationAdminController`, the admin page, `AdminConnectorConfig` and `AdminPortFilter` (section 4.8, A1 to A4);
  - integrity checks I1 to I11 and DQ1 on the admin page, reusing `MigrationReconciliation` and `sql/reconciliation.sql`; the `MIGRATION_AUDIT` file log;
  - a golden regression run for each stage below, with its report generated under `target/api-comparison/<label>-03b-stage<N>/`.

Stages 1 to 4 run in **one running application** in `mode=migration`, with the route changed at runtime. Stage 5 is the final class switch, which needs a restart.

| Stage | Settings | How it's set | API must be |
|---|---|---|---|
| 1 | `mode=migration`, `LEGACY_ONLY` | Startup | Exact match |
| 2 | `BOTH_RETURN_LEGACY` | Runtime `POST` | Exact match, zero parallel mismatches, and **zero `MIGRATION_DISCREPANCY` logs (R3)** |
| 3 | `BOTH_RETURN_MODERN` | Runtime `POST` | Approved match (ID1/ID2 only), zero parallel mismatches and zero `MIGRATION_DISCREPANCY` logs (R3, required to enter this stage and to stay in it). **Gate:** the migration report meets R4 (zero unexplained rejections, no operational record rejected; zero rejections on test data) and reconciliation is clean (D3, D4) |
| 4 | `MODERN_ONLY` | Runtime `POST` | Approved match (ID1/ID2 only) |
| 5 | `mode=modern` | Property, restart | Approved match (ID1/ID2 only). **Go-live gate:** `DiscrepancyGateIT` passed with zero discrepancy logs on the release commit (R3). This becomes the default in S5 |

- Acceptance:
  - all four stages pass;
  - the metrics report response times for both sides;
  - an error on the side not returned never changes the response;
  - switching back to `mode=legacy` restores exact baseline responses;
  - `MigrationRouteRuntimeIT`: a route change at runtime takes effect on the next request; a request in flight finishes on the route it started with; an unknown value returns 400 and keeps the route; the golden files match after every switch; in `legacy` and `modern` modes `/admin/loan-service/route` returns 404;
  - `AdminAccessIT`, `IntegrityCheckIT`, `DiscrepancyLoggingTest` and `MigrationBoundaryTest` pass;
  - **`DiscrepancyGateIT` passes with zero discrepancy logs (R3);**
  - audit entries appear in `logs/migration-audit.log`.

**S4: Validation tests completed (Task 4).** Branch `feature/rakhitha/s4-regression-report`.
- Work: check that `allowed-differences.json` holds only ID1 and ID2, with their reasons; check the report covers every endpoint; commit the final summary `docs/test-reports/04-final/README.md` comparing `00-baseline` with every mode.
- Acceptance: all 20 cases are `IDENTICAL` in `mode=legacy` on the final code (R2, the plumbing is transparent), and `IDENTICAL` or differ only by the approved ID1 rule in `migration` and `modern` modes; `allowed-differences.json` holds only ID1 and ID2; and the R1, R2 and R3 checks pass (zero discrepancy logs).

**S4B: Performance dataset and benchmark (B3).** Branch `feature/rakhitha/s4b-performance`. Depends on S4: all accuracy work is complete, and the R1, R2 and R3 checks pass.
- *As an* architect, *I want* to compare legacy and modern performance on realistic data volumes, *so that* the benefit of the typed schema is measured rather than assumed.
- Work: `PerfDataGenerator`, the benchmark databases, `migration/perf/legacy-indexes.sql` (V2), `SchemaPerformanceBenchmarkTest` (Q1 to Q4), the Maven `performance` profile, and the report under `docs/test-reports/perf/`.
- Acceptance:
  - data is generated only in legacy format and moved to modern only by the S2 migration code;
  - the benchmark doesn't run if any accuracy test fails;
  - the same seed produces the same data;
  - I1 to I11 and DQ1 pass on the generated data, and the DTO sample has zero discrepancies, before measuring;
  - the default build doesn't run the benchmark;
  - the `small` tier report has V1, V2 and V3 figures for every operation;
  - the frozen files are unchanged.

**S5: Document the migration and clean up (Task 5).** Branch `feature/rakhitha/s5-docs-cleanup`.
- Work:
  - `docs/DATA_SOURCE_MIGRATION_NOTES.md` covering **every design decision with its reasoning**: each ADR (ADR-01 to ADR-20) gets its own entry with the decision, the alternatives considered and why it was chosen, in plain language. Also a **Deviations from the requirements** section (section 9C: DV1 to DV5, including the DV5 allowed-values tables), a **Decisions** section with the technology decisions (section 1C, TD1 Flyway, copied word for word), an **Assumptions** section (section 1B copied word for word: AS1, its evidence, reasoning, alternatives, consequences and how to reverse it), patterns, how to run things, and an **Intentional differences** section (ID1 and ID2 from section 9B) and a **Known limitations** section (KL3 to KL9 from section 9A, with root cause, why kept and recommended fix), and a **Production blockers** section listing KL8 (SSN re-encryption) as an item that must be closed before any production migration, a **Dropped data** section (KL9: every legacy column not carried over, why, whether it can be recreated, its stop check and the owner's confirmation), a **Data-quality baseline** section (the DQ rules, the seed findings and DQ1), a **Rejection policy** section (R4: approved categories for non-operational records, operational rejections block go-live) and the **retention purge suggestion** from S6 step 0;
  - `application.properties` with modern as primary (section 4.6) and `app.loan-service.mode=modern`;
  - `@Deprecated` added to every class in `legacy.*`. `LegacyCodeIntegrityTest` ignores that annotation, so its manifest doesn't change;
  - update the README;
  - save the final report `docs/test-reports/05-final/`;
  - **removal check:** on a scratch branch, delete the `migration` folders (package, resources and tests), then run the full suite in `legacy` and `modern` modes. Record the result in the final report.
- Acceptance: Task 5 deliverables are present; `MigrationNotesCompletenessTest` (plain JUnit) checks that the notes contain every decision ID (ADR-01 to ADR-20, TD1, AS1, DV1 to DV5, ID1, ID2, KL3 to KL9, R1 to R4, DQ1), and that each ADR entry has a decision, alternatives and reasoning part; the full test suite and API regression pass, with the golden files replayed again in `mode=legacy` after the `@Deprecated` change (R2); and the removal check passes.

**S6: Document the production removal and retention (documented only, not carried out).** Branch `feature/rakhitha/s6-production-removal-doc`. Depends on S5.
- *As an* operator, *I want* written, tested steps for removing the migration-only code once cut-over is verified, and a clear rule for keeping the evidence, *so that* nothing migration-only stays in production and nothing needed for audit is lost.
- **Not done in this exercise:** no code, reports or data are deleted. `migration`, the legacy code, `docs/test-reports/**`, the golden files, `backups/` and `logs/` all stay.
- Work: a **"Production removal and retention"** section in `docs/DATA_SOURCE_MIGRATION_NOTES.md`, plus a `docs/CHANGELOG.md` entry:
  0. **Step 0, production migration gate (R4):** prerequisites: production blockers KL8 (SSN encryption) and KL9 (dropped data that cannot be recreated) are closed with the key owners and the data owner. **Suggested:** purge legacy data whose retention period has expired, in the legacy system under its own approved retention process with a backup first (never by the migration utility, which doesn't write to legacy, I8). This reduces the chance of irrelevant old data slowing or failing the migration and cuts the number of rejections to review. Then take a copy of production data and run `--migrate` against it as a rehearsal, in a non-production environment. For every error or change-log line: fix the mapping or the data at source, or record an approved decision. Repeat until a rehearsal run is flawless. Then run the parallel run on that data with zero discrepancies (R3). On cut-over day, the real run must be flawless too; any error means restore from the backup and no go-live. Archive every rehearsal's report, change log and log with the release. Run the production performance tests from section 7.8 in the same rehearsal environment.
  1. **Step 1, when the rollback window ends (changed after S6, was "after cut-over is verified"; notes 17.3):** delete the `migration` folders in one step (section 4.8, *Designed for removal*). The utility, parallel run and admin page go together, after the rollback window ends. Expected result: only files under the `migration` folders change; the full suite and API regression pass in `mode=modern`; `mode=migration` fails startup with the clear message; port 8081 is no longer opened.
  2. **Step 2, when legacy is retired:** remove the legacy code (`legacy.*`, `schema-legacy.sql`, `data-legacy.sql`) once it is no longer needed for rollback. Right after step 1: the migration code stays as long as `mode=legacy` is a rollback path, because after a rollback legacy can get new data and must be migrated again from an empty `MODERN` (notes 17.2).
  3. **Retention:** never delete `docs/test-reports/**` (baseline, seed run, final and performance summaries; per-story reports are regenerated by each build, section 7.4), `src/test/resources/golden/**`, `backups/` with their manifests, or the `MIGRATION_AUDIT` entries in `logs/`. Archive them with the release as the before and after migration evidence.
- Acceptance:
  - the section exists and is linked from `docs/CHANGELOG.md`;
  - step 1 is backed by the S5 removal check (scratch branch, not merged), whose result is in `docs/test-reports/05-final/`;
  - no file outside `docs/` changes in S6.

**Bonus (optional, after S5):**
- **B1, dual-read flag that switches at runtime:** this is now part of the core work, delivered in S0B and S3B. In `mode=migration`, `POST /admin/loan-service/route` (admin port 8081) switches between the 4 routes with no restart. The implementation class itself is still chosen at startup by `app.loan-service.mode` (section 4.8).
- **B2, reconciliation SQL:** `src/main/resources/migration/sql/reconciliation.sql` (S2.3) is published as `docs/reconciliation.sql`. During migration the same queries can be run from the admin page (integrity checks I1 to I11 and DQ1, S3B). A standalone `docs/reconciliation-compare.sql` also does the comparison in SQL: run in the H2 console of `loandb`, it joins the `LEGACY` and `MODERN` schemas directly (AS1) and compares counts, amount totals, status counts, missing references and per-record fields side by side. It is checked by `ReconciliationCompareSqlTest` against the seed data and a planted mismatch.
- **B3, performance comparison:** delivered by story S4B on a generated dataset (section 7.8). The `ParallelRunMetrics` timings from migration mode are only a check on the overhead.

---

## 9. Differences Against the Baseline: R1 Review

Each candidate difference found during design is resolved below: by an owner-approved intentional difference (section 9B), by the design, or by a cutover gate.

| # | Candidate difference | Visible in seed data? | Resolution under R1 |
|---|---|---|---|
| D1 | Typed `DECIMAL(12,2)` would show `originalAmount` as `285000.00`. Legacy shows `285000`, because every `LN_ORIG_AMT` value is written as a whole number. Every other amount the API shows already has the scale of its typed column, for example `0.00`, `142567.90` and `4.750` | Yes (5 loans) | **Approved intentional difference ID1** (section 9B, ADR-07). Allowed only as `NUMERIC_SCALE_ONLY` on the approved paths |
| D2 | Legacy sorts payments by the `MM/DD/YYYY` **text**, so `01/15/2026` comes after `12/01/2025`. Sorting by the real date would change the order once a loan has payments in more than one year | No | **Approved intentional difference ID2** (section 9B): sort by the real date, newest first. Allowed only as `CHANGED_ORDER` on the payments endpoint when the modern order is correct |
| D3 | Rows the migration rejects (unknown or `null` codes, bad values, orphans) would be missing from modern responses, while legacy shows them (for example with status `"Unknown"`) | No | **Cutover gate.** S3B stages 3 and 4 are blocked until the migration report shows **zero rejected rows**. Rejected rows must be fixed at the source, or by a documented data correction approved by the owner |
| D4 | Modern takes `borrowerName` from the linked borrower; legacy takes it from the copied name columns | No (the names match) | **Hard stop (KL9).** `--migrate` fails on any name mismatch, because the copy would be lost and the API would change; reconciliation must also show zero mismatches (section 7.5) |

`allowed-differences.json` holds **only ID1 and ID2**. Any other entry would be a new exception to R1 and needs the owner's explicit approval.


## 9A. Known Limitations Kept for Contract Compatibility

These are known weaknesses of the current API. Under R1 we **deliberately keep them** after the migration, so no consumer breaks. They are listed here so they can be presented in the final report. In S5 they are copied into `docs/DATA_SOURCE_MIGRATION_NOTES.md` under "Known limitations". Each one is pinned by a test, so it can only be changed on purpose.

KL1 (decimal places) and KL2 (payment order) were approved as intentional differences and moved to section 9B as ID1 and ID2. The remaining limitations keep their numbers.

### Other behaviours kept under R1 (same treatment)
| # | Behaviour | Why it is a limitation | Recommended fix |
|---|---|---|---|
| KL3 | An unknown loan or borrower ID returns **HTTP 500** with Spring's default error body (ADR-08) | "Not found" should be 404, and a 500 looks like a server failure to monitoring | Future improvement, **not done now because it can break existing clients** that rely on the 500 status and body: a `@ControllerAdvice` that returns 404, released as a separate, versioned and announced contract change |
| KL4 | `GET /api/loans/{unknownId}/payments` returns **200 `[]`** instead of 404 | Callers can't tell "no payments" from "no such loan" | Same future improvement as KL3, and not done now for the same reason: clients may rely on the 200 `[]` |
| KL5 | `GET /api/borrowers` returns `"loans": null` for each borrower; `GET /api/borrowers/{id}` returns the loans | The same field has two meanings (not loaded vs empty) | Leave the field out of the list response, or always fill it, in a versioned contract |
| KL6 | Dates are returned as `MM/dd/yyyy` strings, not ISO-8601 | Depends on locale, and clients must parse it | ISO-8601 (`yyyy-MM-dd`) in a versioned contract |
| KL7 | `property_type` stores an English display label ("Single Family Residence") instead of a code (DV4, ADR-06) | Display text lives in the data: renaming a label means a data change, and the API can't be translated for other languages or locales | Store a stable code (`SFR`, or a meaningful code such as `SINGLE_FAMILY`), with a CHECK constraint or lookup table, and turn it into display text in code through an enum or Spring `MessageSource` lookup, so it can be translated per locale (internationalisation). Needs a Flyway `V2` that converts the stored labels to codes, plus a versioned API contract if the output text changes |
| KL8 | **Production blocker.** `ssn_hash` holds the legacy `BORR_SSN_ENCR` value copied unchanged (C7). The mapping recommends re-encryption, but nothing in the repo (code, POM, properties, docs or the history of `main` and `rakhitha/main`) says which algorithm or key was used, where the key is, or how to decrypt. The legacy code never reads the column. The seed values `ENC_XXX_001` to `ENC_XXX_005` don't look like real ciphertext, but that is an inference. The column is named "hash" while it holds the legacy value | SSN is critical PII. Re-encrypting needs the plaintext, so it needs the legacy key; dropping or transforming the value would lose data that can't be recovered. Kept unchanged on purpose (approved by Rakhitha): the migration copies it as opaque text, the expected-rows test checks it equals the legacy value for every borrower, and the change log, audit log and reports mask it | **Must be investigated and closed before a production migration.** With the owners of the legacy keys: confirm the format, algorithm and key location; decide between a keyed hash (HMAC, if the SSN is only used for matching) and managed-key encryption (if it must be read back, then also rename the column); run a reviewed one-off conversion job and a Flyway `V2`. Until KL8 is closed, the R4 production rehearsal can't start and there is no go-live |
| KL9 | **Production blocker: dropped data that cannot be recreated (approved by Rakhitha).** `column_mappings.md` drops 4 legacy columns. Once `LEGACY` is retired they are gone for good, so each drop must be confirmed by the data owner before production; if a drop is a mistake, the modern schema must keep the column (Flyway `V2` plus a mapping change) before the production migration. **`BORR_REC_TYP`** (borrower record type; seed: `PRI` ×5): no modern column; any other value (for example a co-borrower) would lose a relationship the modern schema can't hold. **Stop check:** `--migrate` fails if any value other than `PRI` is found, until the business decides where it goes. **`CDW_LN_ACCT.BORR_FST_NM`, `BORR_LST_NM`** (copied borrower name): recreatable from the borrower FK only while they equal the master; today's API reads `borrowerName` from these copies. **Stop check (D4 made a hard stop):** `--migrate` fails on any copied name that differs from the borrower master. **`BORR_SSN_LST4`** (copied SSN last 4; seed values equal the phone suffix): cannot be recreated, because `ssn_hash` holds a value whose encryption is unknown (KL8). **Stop check:** closed together with KL8; the key owners confirm whether it is needed and whether the real value can be recovered. Until then the `LEGACY` schema is archived with a verified backup and never dropped |

**Report summary:** the migration fixes the **storage**: typed, normalized and with foreign keys. It deliberately keeps the **presentation** of the old contract. It also makes two approved, documented improvements (ID1, ID2, section 9B). KL3 to KL9 make up the list of further contract changes we recommend, each to be approved and released separately after the migration.

## 9B. Approved Intentional Differences

Task 4 asks us to "Document any intentional differences (e.g., date format changes)", and its success criteria accept differences that are "documented and justified" as long as both data sources "produce the same business-meaningful results". The owner approved the two differences below. They are the **only** exceptions to R1. Each is listed in `allowed-differences.json` with a narrow rule, so any other difference still fails.

### ID1: Amounts always have the decimal places of their column
| | |
|---|---|
| **Before (legacy)** | `"originalAmount": 285000`. Legacy builds `BigDecimal` from the source text, so the number of decimals depends on how the value was typed. Every `LN_ORIG_AMT` was stored without decimals (`"285,000"`), while other amounts have them (`271432.56`, `0.00`) |
| **After (modern)** | `"originalAmount": 285000.00`. Every amount comes back with the scale of its `DECIMAL` column: 2 for amounts, 3 for `interest_rate` |
| **Business meaning** | Identical: the same number. Financial amounts are normally shown with 2 decimals |
| **Justification** | `modern_tables.sql` defines amounts as `DECIMAL(12,2)` and `DECIMAL(10,2)`. Task 3 asks to "simplify the translation methods" and to have "no more string-to-type parsing", and recreating the legacy formatting would need a special rule for this one field. The output also becomes consistent: today the number of decimals depends on how a value happened to be typed |
| **Visible on seed data** | Yes: `originalAmount` on all 5 loans. No other field changes on the seed data |
| **Allowed rule** | `NUMERIC_SCALE_ONLY` on `$..originalAmount` (and on other amount and rate paths, if future data has text with fewer decimals): the values must be numerically equal, and only the scale may differ |
| **Verified by** | Golden comparison in `approved` mode; a test that pins every amount at its column scale; the parallel run classes it as an approved difference, not a discrepancy |
| **Consumer impact** | None for clients that read JSON numbers. Clients that compare the response as text would see `.00`, which the release notes announce |

### ID2: Payment history sorted by the real date
| | |
|---|---|
| **Before (legacy)** | `LegacyPaymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc` sorts the `MM/DD/YYYY` **text**. That's correct within a year and wrong across years: `12/01/2025` is listed **before** `01/15/2026` |
| **After (modern)** | `ORDER BY payment_date DESC, payment_id DESC` on the typed `DATE` column, so the newest payment always comes first. The payment ID breaks ties, so payments on the same date always come back in the same order |
| **Business meaning** | More accurate. "Newest first" is what the legacy query's name (`…OrderByPaymentDateDesc`) means, and legacy only fails to deliver it because of the text type |
| **Justification** | It fixes a defect that only exists because of the VARCHAR schema, which is what the migration is for. It's also simpler and uses the existing `idx_payments_date` index |
| **Visible on seed data** | No. All 10 payments fall in Nov to Dec 2025, so the golden files are unchanged |
| **Allowed rule** | `CHANGED_ORDER` on `GET /api/loans/{id}/payments`, only when the modern list is the same set of payments and is correctly sorted by date descending |
| **Verified by** | An edge-case test with payments across a year boundary (legacy wrong, modern correct); the parallel run classes it as an approved difference |
| **Consumer impact** | Clients that take the first entry as the latest payment now get the right one |


---

## 9C. Deviations from the Requirements

These are places where the plan does something other than what `docs/MIGRATION_TASKS.md`, `data/modern-schema/modern_tables.sql` or `data/mappings/column_mappings.md` literally says. Each one is approved and justified. S5 copies this section into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Deviations from the requirements".

| # | Requirement (as written) | What we do instead | Reasoning | Approved |
|---|---|---|---|---|
| DV1 | `modern_tables.sql` has no column for the legacy payment ID; `column_mappings.md`: `PMT_SEQ_NBR → id`, "Auto-generated; legacy ID stored if needed" | Add `payments.payment_id VARCHAR(20) NOT NULL UNIQUE` holding the exact legacy value; the API returns it as `paymentId`. `modern_tables.sql` is updated to match | The API returns `paymentId: "PMT-2025120003"` today (R1). The value has a text prefix, so it can't be stored in `id BIGINT`. Without a column it would be lost, and every payment ID in the API would change. The mapping's own wording ("legacy ID stored if needed") anticipates this. It also gives the migration a natural key for safe re-runs | Yes (owner) |
| DV2 | `column_mappings.md`: `id` is "Auto-generated" | `id` = the number in `PMT_SEQ_NBR` (`PMT-2025120001` becomes `2025120001`) when that number is valid and not taken; otherwise a generated number. Every generated one is logged (`ID_GENERATED`) | It keeps the old and new keys visibly linked for support and reconciliation, without depending on it: `payment_id` stays the source of truth. The ID sequence is restarted above the highest ID after the run, so later rows are auto-generated as the mapping says | Yes (owner) |
| DV3 | Task 3, step 1: "Update `LoanService.java` to use modern repositories instead of legacy repositories" | The original class is moved unchanged to `legacy.service.LoanService` (only `package`/`import` lines and `@Deprecated` change). A new `service.LoanService.java` uses the modern repositories | Editing the original would destroy the baseline we compare against and the rollback target (R2). The final `service/LoanService.java` reads the typed repositories, so the step's outcome is met. `LegacyCodeIntegrityTest` proves the original logic is unchanged | Yes (owner, ADR-18) |
| DV4 (M2) | `column_mappings.md`: `PROP_TYP_CD` → `property_type`, "Expand: SFR→Single Family, CND→Condominium, etc." | Store the labels the API returns today: `SFR` → "Single Family Residence", `CND` → "Condominium", `MFR` → "Multi-Family Residence", `TWN` → "Townhouse"; an empty code is stored as `NULL` and shown as "Unknown", as today; unknown codes are rejected and logged | The mapping's "Single Family" would change `propertyType` for 3 of the 5 seed loans (breaks R1), or force a label-to-label conversion in the service (against Task 3). The mapping's "etc." leaves `MFR` and `TWN` undefined, so the legacy labels are the only source. Not the ideal design; see KL7 | Yes (Rakhitha) |
| DV5 (M3) | `modern_tables.sql` header: "Enum-like status fields with CHECK constraints", but the DDL defines none | Flyway V1 adds CHECK constraints on the 5 columns with a closed value list (tables below). The 3 open-ended columns get none. The migration rejects an unknown code before insert (logged as `REJECTED`), so a CHECK violation never aborts a run | Does what the specification says it intends, and protects the data at database level too, not only through the Java enums: a later script, data fix or other client can't store an invalid value. The open-ended columns are left alone because the sources say "etc." or give no list, so a constraint would reject valid real data. The lists match the specification but **can't be proven complete for production data**: real loan systems often also have statuses such as paid off, charged off or foreclosure, or failed payments. None are invented here. The R4 production rehearsal reveals any other code. Adding a value means updating the enum, `LegacyCodeMapper`, the API label and a Flyway `V2` that changes the constraint | Yes (Rakhitha) |

**DV5 allowed values (constrained columns):**

| Modern column | Legacy code → stored value | API label (from the enum, at output) | Seed data uses | Sources that agree |
|---|---|---|---|---|
| `loan_accounts.status` | `ACT`→`ACTIVE`, `CLO`→`CLOSED`, `DFT`→`DEFAULT`, `FRB`→`FORBEARANCE` | "Active", "Closed", "Default", "Forbearance" | `ACT` ×5 | Mapping, legacy schema comment, legacy service |
| `payments.type` | `REG`→`REGULAR`, `EXT`→`EXTRA`, `PRT`→`PARTIAL`, `PRE`→`PREPAYMENT` | "Regular", "Extra", "Partial", "Prepayment" | `REG` ×10 | Mapping, legacy schema comment, legacy service, modern DDL comment |
| `payments.status` | `PST`→`POSTED`, `REV`→`REVERSED`, `NSF`→`NSF`, `PND`→`PENDING` | "Posted", "Reversed", "Non-Sufficient Funds", "Pending" | `PST` ×10 | Mapping, legacy schema comment, legacy service, modern DDL comment |
| `borrowers.status` | `ACT`→`ACTIVE`, `INA`→`INACTIVE` | Not in the API | `ACT` ×5 | Mapping only (no legacy schema comment) |
| `loan_products.rate_type` | Copied as is: `FIXED`, `VARIABLE` | Not in the API | Both | Legacy and modern DDL comments |

`loan_products.is_active` is a `BOOLEAN` (`ACT`→`true`, `INA`→`false`, anything else rejected), so it needs no CHECK.

**DV5 open-ended columns (no constraint):**

| Modern column | Values in the sources | Seed data uses | Why no constraint |
|---|---|---|---|
| `loan_products.type` | `FXD`, `ARM`, `FHA`, `VA`, "etc." | All 4 | The legacy comment says "etc."; the mapping says "Direct copy" |
| `loan_accounts.property_type` | The 4 labels of DV4; the mapping says "etc." | `SFR` ×3, `CND` ×1, `TWN` ×1 | Stores display labels (DV4); KL7 plans a move to codes |
| `borrowers.employment_status` | No list anywhere | `EMPLOYED`, `SELF-EMP`, `RETIRED` | No defined list; the mapping says "Direct copy" |

Not deviations, but intentional output differences: ID1 and ID2 (section 9B). Assumptions where the text is open: AS1 (section 1B).

## 10. Risks
| Risk | Mitigation |
|---|---|
| Legacy list order is not guaranteed (it is whatever order H2 scans the table in) | Migrate in the order rows are read from the legacy table; sort modern lists by `id`; the golden `ORDER_CHANGED` check catches any change |
| With two `EntityManagerFactory` beans, open-in-view covers only the `@Primary` one, so lazy loading outside a transaction can fail | Read-only transactions on the service, and finders that load related rows in the same query (section 4.3) |
| Shared in-memory databases between test contexts | Unique database names per test context (section 7.7) |
| A migration problem is found after the data was committed | Pre-flight backup with a verified manifest; L2 restore; legacy is never written (section 4.7) |
| Golden files get changed by accident | Recorded once at S0; changes are visible in the diff and flagged in review (ADR-11) |
| Admin route exposed to users | Only in `mode=migration` with the switch enabled (A1); served only on a loopback admin port, with 404 on the public port (A2); `Origin` and token checks (A3); audit log (A4); the whole module is deleted before production (S6) |
| Migration-only code is hard to remove | One `migration` package, one resources folder and one properties file; `MigrationBoundaryTest`; the S5 removal check |
| Route changed in the middle of a request | The route is read once per request |
| Hidden mapping errors in columns the API doesn't show | Reviewed expected data file (section 7.5); `MappingCoverageTest` against `column_mappings.md` (section 3.5) |
| The plan drifts from `modern_tables.sql` or `column_mappings.md` | `SchemaConformanceTest` and `MappingCoverageTest` fail on any departure that isn't listed (M1 to M3) |
| Legacy path changed by new wiring or the adapter, with no hash change | `LegacyAdapterDelegationTest`, `LegacyPathWiringTest`, goldens in `mode=legacy`; redeploying the S0 tag remains possible |
| `ssn_hash` holds the legacy encrypted value; the document recommends re-encrypting, but there is no information on how (C7) | Copied unchanged so the PII isn't lost; masked in all logs and reports. Recorded as production blocker KL8: it must be closed with the key owners before the R4 production rehearsal and go-live |

---

## 11. Open Questions for Review
1. **Resolved:** add `payments.payment_id` and derive `id` from it where possible (DV1, DV2, section 9C).
2. **Resolved:** `property_type` stores the labels the API returns today (DV4, ADR-06). Storing a code with a translatable lookup is a documented future improvement (KL7).
3. **Resolved:** decimal places (ID1) and the real date sort (ID2) are approved as intentional differences (section 9B).
4. **Resolved:** keep the 500 for unknown IDs (ADR-08). A 404 is a documented future improvement (KL3, KL4), not done now because it can break clients.
5. **Resolved:** the migration is a separate utility (`--migrate`) that reads and writes with `JdbcTemplate` (ADR-03, ADR-09).
6. **Resolved:** `DATA_SOURCE_MIGRATION_NOTES.md` goes in `docs/`. Also resolved: one database with two schemas (AS1, ADR-19).
7. **Resolved:** backups go in `./backups/` (ignored by git), a restore runs through `--migrate --app.backup.restore-from=<dir>`, and the utility exits with 1 if the backup fails (ADR-13).
8. **Resolved:** the interface `LoanOperations`, the delegating adapter and the `app.loan-service.*` property names are approved (ADR-14, ADR-15). Condition: every design decision is documented with its reasoning in the migration notes (S5, `MigrationNotesCompletenessTest`).
9. **Resolved:** M3 approved as DV5: CHECK constraints on the 5 closed value lists, none on the 3 open-ended columns (section 9C).
10. **Resolved:** `BORR_SSN_ENCR` is copied unchanged into `ssn_hash` to avoid losing PII. Re-encryption is suggested, but the repo has no information to do it; recorded as production blocker KL8, which must be closed before a production migration (C7, KL8).
11. **Resolved:** loopback admin port 8081 with `Origin` and token checks, no Spring Security. Everything that goes away with the migration code lives in one place: package `com.workshop.loanservice.migration` (`utility`, `parallelrun`, `admin`), `src/main/resources/migration/` and the matching test folders (section 4.8).
12. **Resolved:** on-demand benchmark (`-Pperformance`) with perf-only legacy indexes in test resources, using deliberately small tiers to limit platform cost: `small` (default, 24,000 payments) and optional `medium` (120,000 payments). Realistic production performance tests are recommended before go-live (section 7.8).
13. **Resolved:** integrity checks I1 to I11 plus DQ1, covering every `MIGRATION_TASKS.md` success criterion (I11 added for Task 2's "correct FK references"); audit trail in the dedicated non-rotating `logs/migration-audit.log`.
14. **Resolved:** Flyway runs at server start-up in every mode, including `legacy`, where it only creates the empty `MODERN` tables (section 1C).

---

## 12. Why I recommend this design
- **Safety first.** We record today's behaviour before changing any code. Every story then has to pass a strict, categorized comparison against that record, so the risk the workshop worries about most, breaking the API, is checked by the build, not by hand.
- **Smallest change, and consistent with the project.** It uses the same stack, layers, injection style and error handling, with no new libraries. The legacy code keeps its logic unchanged (only its package moves), and a test checks that. Controllers change only the type they inject, and DTOs don't change.
- **Follows the workshop tasks.** The stories line up one-to-one with Tasks 1 to 5. The only extra is S0, which Task 4's "before" capture requires.
- **Easy to review and to reverse.** Each story is a small feature branch with a change log entry, a story document and a saved test report. Rollback is a single property, `app.loan-service.mode=legacy`, which runs the original code. The migration mode lets us compare results and timings with real traffic before cutover.
