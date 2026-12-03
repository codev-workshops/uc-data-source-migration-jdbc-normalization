# Data Source Migration Notes

**Task 5 deliverable.** What was migrated, every decision with its reasoning, the patterns used, how to run each part,
and what is still open before production. Sources: the approved [proposal](architecture/00_MIGRATION_PROPOSAL.md)
(sections marked "copied" are taken from it word for word, and each one links to its source), the
[stories](stories) and the [change log](CHANGELOG.md). The [document map](#document-map) below lists every other
document and report. For non-technical readers there is a [stakeholder summary](MIGRATION_NOTES_STAKEHOLDER_SUMMARY.md)
of these notes.

> **State at the end of this exercise:** `app.loan-service.mode=modern` is the default. Nothing is cleaned up: the
> `migration` package, the `legacy` code (flagged `@Deprecated`), the `LEGACY` schema, reports, logs and backups all
> stay. Production removal is documented, not carried out ([section 17](#17-production-removal-and-retention) and
[cut-over plan phase 6](architecture/06_PRODUCTION_CUTOVER_PLAN.md#9-phase-6-close-out)).

## Document map

Start with the stakeholder summary or section 1 below, then follow the links.

| Area | Document | What it holds |
|---|---|---|
| Overview | [Stakeholder summary of these notes](MIGRATION_NOTES_STAKEHOLDER_SUMMARY.md) | These notes in plain language: result, safety, open decisions, production steps |
| Overview | [Stakeholder brief](architecture/04_STAKEHOLDER_BRIEF.md) | The plan in plain language, written before the work started |
| Overview | [README](../README.md) | Build, run and test commands |
| Task | [Migration tasks](MIGRATION_TASKS.md) | The assignment: Tasks 1 to 5 and their success criteria |
| Task | [Modern schema spec](../data/modern-schema/modern_tables.sql), [column mappings](../data/mappings/column_mappings.md) | The given target schema and legacy-to-modern column mapping |
| Design | [Migration proposal](architecture/00_MIGRATION_PROPOSAL.md) | The approved design: rules R1 to R4, assumptions, decisions, ADRs, mapping rules, testing strategy, risks |
| Design | [Current architecture](architecture/01_CURRENT_ARCHITECTURE.md) | The legacy service as it was before the migration |
| Design | [Transition architecture](architecture/02_TRANSITION_ARCHITECTURE.md) | Legacy and modern side by side, the migration utility and the parallel run |
| Design | [Final architecture](architecture/03_FINAL_ARCHITECTURE.md) | The modern-only service after the migration code and legacy are removed |
| Plan | [Implementation plan](architecture/05_IMPLEMENTATION_PLAN.md) | Stories S0 to S6 with their order, scope and status |
| Plan | [Production cut-over plan](architecture/06_PRODUCTION_CUTOVER_PLAN.md) | Phases 0 to 6, roles, go/no-go gates and rollback levels L1 to L4 |
| Stories | [S0](stories/S0-api-baseline.md), [S0B](stories/S0B-service-interface.md), [S1](stories/S1-modern-persistence.md), [S2](stories/S2-migration-utility.md), [S3](stories/S3-modern-service.md), [S3B](stories/S3B-parallel-run.md), [S4](stories/S4-final-regression.md), [S4B](stories/S4B-performance.md), [S5](stories/S5-docs-cleanup.md), [S6](stories/S6-production-removal-doc.md) | What each story built, its acceptance criteria and its result |
| Evidence | [S0 API baseline](test-reports/00-baseline/README.md) | The "before" API responses and the legacy data they came from |
| Evidence | [S2 seed migration run](test-reports/02-migration/README.md) | Report, change log and backup manifest of the seed `--migrate` run |
| Evidence | [S4 final regression](test-reports/04-final/README.md) | Legacy and modern compared on every endpoint, in every mode |
| Evidence | [S4B performance](test-reports/04b-performance/README.md) | Benchmark results (ms) and their analysis |
| Evidence | [S5 final report](test-reports/05-final/README.md) | Final test results and the removal check |
| Evidence | [Golden files](../src/test/resources/golden), [approved differences](../src/test/resources/golden/allowed-differences.json) | The recorded API responses every build is compared with, and the ID1/ID2 allow-list |
| Evidence | [Data-quality baseline](../src/test/resources/migration/data-quality-baseline.csv) | The source data-quality findings DQ1 must reproduce exactly ([section 11](#11-data-quality-baseline-dq1)) |
| Evidence | [Seed pre-check](seed-precheck/analyze_seed.py) and its [output](seed-precheck/output.txt) | The planning check of the seed data against the mapping rules |
| History | [Change log](CHANGELOG.md) | Every change, story by story |

## 1. Summary

| Task | Delivered | Story |
|---|---|---|
| 1. Modern data source | Flyway `V1` (`MODERN`), typed entities with enums and relationships, modern repositories; two data sources on one H2 file database (AS1) | [S1](stories/S1-modern-persistence.md) |
| 2. Migration utility | `java -jar loan-service.jar --migrate`: verified backup, strict parsing and mapping, payment IDs, change log, checks KL9/D4/I1–I11/DQ1, report, exit code | [S2](stories/S2-migration-utility.md) |
| 3. Modern service | `service.LoanService` on the modern repositories, chosen by `app.loan-service.mode`; the original moved unchanged to `legacy.*` | [S0B](stories/S0B-service-interface.md), [S3](stories/S3-modern-service.md) |
| 4. Regression | 20 golden cases recorded once (S0), replayed in every mode; only ID1/ID2 differ | [S0](stories/S0-api-baseline.md), [S4](stories/S4-final-regression.md) |
| 5. Documentation | This file; [`application.properties`](../src/main/resources/application.properties) defaults to `mode=modern`; every `legacy.*` class `@Deprecated` | [S5](stories/S5-docs-cleanup.md) |
| Bonus: runtime switch | `mode=migration`: 4 routes switched at runtime from a loopback admin page, live legacy/modern comparison (R3) | [S3B](stories/S3B-parallel-run.md) |
| Bonus: reconciliation SQL | [`src/main/resources/migration/sql/reconciliation.sql`](../src/main/resources/migration/sql/reconciliation.sql), run by `--migrate` and the admin page | [S2](stories/S2-migration-utility.md), [S3B](stories/S3B-parallel-run.md) |
| Bonus: performance | Generated legacy-format data, V1/V2/V3 benchmark (`-Pperformance`) | [S4B](stories/S4B-performance.md) |

**Result:** the migration fixes the storage (typed, normalized, with foreign keys) and keeps the API contract. On the
seed data: 5/5/5/10 rows, zero rejections, all checks pass, and the API differs only by the 15 approved ID1 changes.

## 2. Binding rules (R1 to R4, copied)

Source: [proposal section 1A](architecture/00_MIGRATION_PROPOSAL.md#1a-binding-rules).

Every design decision, story and review in this document must follow these rules. A change that would break one of them is not allowed. It has to be escalated for an explicit decision.

| Rule | Statement | What it covers | How it is enforced |
|---|---|---|---|
| **R1: The API contract must not change** | Every endpoint keeps the same request, response and error behaviour before, during and after the migration. **The only exceptions are the owner-approved intentional differences in section 9B (ID1 decimal places, ID2 payment order)**, each with a narrow rule in `allowed-differences.json` | Endpoint paths and HTTP methods; status codes, including today's 500 for unknown IDs and 200 `[]` for an unknown loan's payments; `Content-Type`; JSON field names, nesting, types and `null` handling (for example `"loans":null` in borrower lists); values and their formatting (`MM/dd/yyyy` dates, code labels, name and address composition); list order; the shape of error bodies | S0 golden files, recorded once and never re-recorded ([ADR-11](#adr-11)); the API regression harness run at every story and in every mode ([proposal section 7.3](architecture/00_MIGRATION_PROPOSAL.md#73-api-regression-harness)); the parallel-run comparison in migration mode ([proposal section 4.8](architecture/00_MIGRATION_PROPOSAL.md#48-service-abstraction-implementation-selection-and-parallel-run)). Controllers and DTOs are not changed, apart from the injected type in S0B |
| **R2: Legacy logic must not change; the plumbing around it may** | The legacy business logic keeps running exactly as it does today, as the reference and as the rollback target. Supporting changes **around** it are allowed when the migration needs them or they improve the architecture, as long as the legacy path still matches the golden files on the final code | **Frozen (no logic edits; moved to `legacy.*` in S0B):** `LoanService` (its conversion helpers, lookups and error throwing); the `Legacy*` entities and repositories; [`schema-legacy.sql`](../src/main/resources/schema-legacy.sql) and [`data-legacy.sql`](../src/main/resources/data-legacy.sql). The legacy data is only read, never written. **Plumbing (may change, must stay transparent):** the [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java) interface, [`LegacyLoanServiceAdapter`](../src/main/java/com/workshop/loanservice/legacy/service/LegacyLoanServiceAdapter.java), the injected type in the controllers, and the data source, EntityManagerFactory and transaction manager configuration | **1. Frozen files:** [`LegacyCodeIntegrityTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyCodeIntegrityTest.java) compares each frozen file with its `main` version after removing **only** the `package` and `import` lines and `@Deprecated`; everything else must be identical (SHA-256 of the normalized text, manifest recorded from `main` in S0). **2. Legacy path on the final code:** the golden regression runs in `mode=legacy` in every story and **again on the final code in S4 and S5**, after all plumbing is in, so it proves the plumbing broke nothing. **3. Supporting checks (cheap, kept):** [`LegacyAdapterDelegationTest`](../src/test/java/com/workshop/loanservice/legacy/service/LegacyAdapterDelegationTest.java) (pure pass-through) and [`LegacyPathWiringTest`](../src/test/java/com/workshop/loanservice/legacy/LegacyPathWiringTest.java) (adapter, the one `LoanService`, the legacy data source on the `LEGACY` schema). **Data:** read-only legacy transactions. The only planned changes to frozen files are the move into `legacy.*` in S0B and `@Deprecated` in S5. Neither changes logic, and the normalized comparison ignores exactly those lines |
| **R3: Go-live requires zero discrepancy logs** | Cutover to modern (S3B stage 3 onward, and `mode=modern`) is allowed only if the tests pass with **zero `MIGRATION_DISCREPANCY` error logs** | Every legacy vs modern difference that [`MigrationLoanService`](../src/main/java/com/workshop/loanservice/migration/parallelrun/MigrationLoanService.java) finds, **except the approved ID1 and ID2 differences** ([proposal section 9B](architecture/00_MIGRATION_PROPOSAL.md#9b-approved-intentional-differences)), which are counted separately as `approvedDifferences` and logged at `INFO`. That covers: a different value, field, type, order or `null`, and a different outcome (one side throws, or the two throw different exceptions) | [`DiscrepancyGateIT`](../src/test/java/com/workshop/loanservice/migration/parallelrun/DiscrepancyGateIT.java) runs the full golden regression in `mode=migration` with `BOTH_RETURN_LEGACY` and `BOTH_RETURN_MODERN`. It forces `discrepancy-check.enabled=true`, captures the logger with Logback's `ListAppender` (already on the classpath), and fails on any event. During a manual parallel run, `grep -c MIGRATION_DISCREPANCY logs/loan-service.log` must be 0 and the `mismatches` and `errors` metrics must be 0. Turning the checks off (for example in the `perf` profile) never makes the gate pass, because the gate test turns them on itself |
| **R4: Go-live requires a flawless migration on the data being migrated** | No go-live until a `--migrate` run on the data that will actually be migrated finishes with **no errors**. A clean run on the provided seed data certifies the migration **only for that data**. For production, the same gate must be met on production data: first on rehearsal copies, then on the real cut-over run | "No errors" means exit code 0, zero `REJECTED`, `CHILD_OF_REJECTED` and `DUPLICATE_SKIPPED` lines, all of I1 to I11 and DQ1 passing, and every other change-log line (`ID_GENERATED`, `BLANK_TO_NULL`, `TRIMMED`, `KEPT_AS_STORED`) reviewed and accepted. On the seed data there must be no change-log lines at all apart from the summary counts | [`CleanMigrationGateIT`](../src/test/java/com/workshop/loanservice/migration/utility/CleanMigrationGateIT.java) (S2) runs `--migrate` on the unmodified seed data and fails on any of the above. For production, the documented rehearsal procedure (S6, step 0) must be followed, with its evidence archived. Any error in the real cut-over run means restore from the backup and no go-live. Open production blockers (KL8 SSN encryption; KL9 dropped data that cannot be recreated) must be closed before the first production rehearsal Rejection policy (approved by Rakhitha): a rejected **non-operational** record is acceptable only with an approved reason category: `DUPLICATE` (a copy of a migrated record), `INCOMPLETE_INACTIVE` (incomplete, and the customer no longer exists), or `OBSOLETE` (too old, or too corrupt to correct or make sense of). Each is listed by key, category and approver in the report and change log; its records then no longer appear in the API, which is documented. Any rejected **operational** record blocks go-live: a loan with status `ACT`, `DFT` or `FRB`, its borrower and product, and its payments. **All test data must migrate with zero rejections** (approved by Rakhitha): the seed data, the generated performance data (S4B) and every test fixture. The only exception is a test that plants a bad row on purpose to prove it is rejected; such a test asserts exactly the planted rejections and no others |

**Why R2 allows plumbing changes, and how they are verified.** Running two data sources side by side and choosing an implementation at startup can't be done without some plumbing: the interface, the adapter, and our own data source and transaction configuration. The interface also improves the design, because controllers depend on an abstraction rather than a concrete class. So R2 freezes the **logic**, not the wiring, and proves the wiring by results:
1. **The logic is unchanged:** the frozen files are identical to `main` apart from their `package` and `import` lines and `@Deprecated` (normalized hash test).
2. **The plumbing is transparent:** the golden files are replayed against the legacy path (`mode=legacy`) after every story, and **on the final code**. If any plumbing change altered legacy behaviour, a golden case fails.

**Coverage: today's data vs future data.**

| Concern | Today's data (seed) | Future data (anything not in the seed) |
|---|---|---|
| Legacy path still behaves the same | Golden regression in `mode=legacy` on the final code | — (legacy logic is frozen, so it behaves as before on any data) |
| Modern gives the same answers as legacy | Golden regression in `migration` and `modern` modes | [`MigrationLoanService`](../src/main/java/com/workshop/loanservice/migration/parallelrun/MigrationLoanService.java) in a `BOTH_*` route compares every live request at DTO level ([proposal section 4.8](architecture/00_MIGRATION_PROPOSAL.md#48-service-abstraction-implementation-selection-and-parallel-run)) |
| Differences are visible and block go-live | [`DiscrepancyGateIT`](../src/test/java/com/workshop/loanservice/migration/parallelrun/DiscrepancyGateIT.java) (R3) | `MIGRATION_DISCREPANCY` error logs and the `mismatches` metric during the parallel run (R3) |
| Migration is flawless (R4) | [`CleanMigrationGateIT`](../src/test/java/com/workshop/loanservice/migration/utility/CleanMigrationGateIT.java) on the seed data | Rehearsal `--migrate` runs on copies of production data, repeated until clean, then a clean real cut-over run (S6, step 0) |
| Data integrity after migration | Migration validation against the expected-data file | Integrity checks I1 to I11 and DQ1 on demand from the admin page, and the generated benchmark data (S4B) |

The golden files only cover the seed data. The parallel run in migration mode re-checks the result on whatever data arrives later, so the protection keeps working after the tests have run.

**What R1 means for the planned differences.** Section 9 reviews every candidate difference against R1. Each one is resolved by the design or blocked by a cutover gate, so **no contract difference is planned**. An exception would need the owner's explicit approval.

## 3. Assumptions (copied)

Source: [proposal section 1B](architecture/00_MIGRATION_PROPOSAL.md#1b-assumptions).

Assumptions are decisions the task text leaves open. Each one quotes its evidence and says how to reverse it. S5 copies this section word for word into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Assumptions".

#### AS1: legacy and modern live in one database, in two schemas, reached through two data sources

**Assumption.** The legacy tables and the modern tables are in **one H2 database (`loandb`)**, in separate schemas `LEGACY` and `MODERN`. The application reaches them through **two Spring data sources**, one per schema.

**What the task text says** ([`docs/MIGRATION_TASKS.md`](MIGRATION_TASKS.md), quoted exactly):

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

**Consequences** ([proposal section 4.3](architecture/00_MIGRATION_PROPOSAL.md#43-two-data-sources-one-database-task-1)):
- Two data sources, each with its own connection pool, `EntityManagerFactory`, transaction manager, entity packages and `hibernate.default_schema`.
- The legacy SQL files stay unchanged: the `LEGACY` data source sets its schema in the URL, so the unprefixed table names land in `LEGACY`.
- Cross-schema SQL appears only in `sql/reconciliation.sql` and `docs/reconciliation-compare.sql`. The services and controllers never use it.
- Legacy is never written:
  - read-only transactions;
  - backups and restores cover the `MODERN` schema only;
  - integrity check I8 and startup check 3 compare `LEGACY` with the S0 baseline.
- Test contexts share one generated database name across both data sources ([proposal section 7.7](architecture/00_MIGRATION_PROPOSAL.md#77-test-isolation)).

**Limitation.** In a real production migration, the legacy warehouse and the new database are often on different servers. Then the comparison SQL needs a database link (or the Java comparison that [`MigrationReconciliation`](../src/main/java/com/workshop/loanservice/migration/utility/MigrationReconciliation.java) already supports), and backups are taken per server.

**How to reverse it.** Only configuration and SQL change: point the two URLs at two databases, and replace the cross-schema joins in `reconciliation-compare.sql` with `CREATE LINKED TABLE`. Entities, repositories, services, the migration code and the tests stay the same.

**Status.** Approved by the reviewer (Rakhitha). Recorded as [ADR-19](#adr-19).

## 4. Decisions

### 4.1 Technology decisions (copied)

Source: [proposal section 1C](architecture/00_MIGRATION_PROPOSAL.md#1c-technology-decisions).

Decisions where we add something the project doesn't have today. Each one gives the evidence, the reasoning, the alternatives, the consequences and how to reverse it. S5 copies this section word for word into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Decisions".

#### TD1: Flyway versions the `MODERN` schema; the data migration stays a separate Java utility

**Evidence.** The project has no schema-migration tool today: [`pom.xml`](../pom.xml) has only `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `h2` and `spring-boot-starter-test`, and the schema comes from `spring.sql.init` scripts. Nothing in [`docs/MIGRATION_TASKS.md`](MIGRATION_TASKS.md) or the README rules out a new tool. Task 1 asks to "Review [`data/modern-schema/modern_tables.sql`](../data/modern-schema/modern_tables.sql)" and build on the modern schema, but doesn't say how the schema is created.

**Decision.**
- Add `org.flywaydb:flyway-core`, with the version managed by the Spring Boot 3.2.3 parent.
- [`src/main/resources/db/migration/V1__create_modern_tables.sql`](../src/main/resources/db/migration/V1__create_modern_tables.sql) holds [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) plus the approved changes (M1 `payment_id` and M3 CHECK constraints, DV5).
- Spring Boot runs Flyway on the `@Primary` data source (`MODERN`) at start-up, **in every mode, including `legacy`**, before Hibernate checks the tables. In `legacy` mode it only creates the empty `MODERN` tables. Settings: `spring.flyway.schemas=MODERN`, `default-schema=MODERN`, `clean-disabled=true`.
- `LEGACY` stays as it is: the unchanged [`schema-legacy.sql`](../src/main/resources/schema-legacy.sql) and [`data-legacy.sql`](../src/main/resources/data-legacy.sql) run through their own initializer while `LEGACY` is empty. Flyway never touches it.
- The data migration stays the Java `--migrate` utility ([ADR-09](#adr-09)). Flyway changes the schema; the utility moves the data once.

**Reasoning.**
- **This is an architectural modernisation.** After cut-over the modern schema is the system of record and will change. Versioned, checksummed schema changes are the standard way to do that in Spring Boot.
- **Less custom code.** Without Flyway we would write our own "create the tables only while the schema is empty" initializer, which does part of Flyway's job and keeps no version history.
- **Low cost.** One dependency, version-managed by Boot, with H2 support and Boot auto-configuration. No new runtime service.
- **Clear split of jobs.** Schema changes (DDL) are plain SQL in Flyway. The data migration needs Java (parsing, payment ID collisions, backup, change log, integrity checks), so it stays in the utility.

**Alternatives considered.**
| Option | Why not |
|---|---|
| Plain `schema.sql` with a run-once initializer | Custom code; no versioning, so later table changes have no safe path |
| Flyway Java migration that also copies the data | Runs inside server start-up (against [ADR-09](#adr-09)), and can't produce the backup, report, change log and exit code cleanly |
| Flyway for `LEGACY` too | Changes how legacy is created, which R2 forbids; legacy is frozen and only read |

**Rules that keep Flyway and the utility from conflicting.**
| Risk | Rule |
|---|---|
| A later `V2` changes columns and breaks the utility's inserts | The utility reads `flyway_schema_history` and runs only when the schema version is exactly the one it was written for (`V1`). Otherwise it stops with exit code 1. The data migration happens at cut-over, before any `V2` |
| Someone edits `V1` after it has run | Flyway's checksum check (`validate-on-migrate`, on by default) fails start-up. Applied files are never edited; every change is a new file |
| A restore leaves data and schema version out of step | `flyway_schema_history` lives in `MODERN`, so a `MODERN` backup and restore ([proposal section 4.7](architecture/00_MIGRATION_PROPOSAL.md#47-data-backup-and-rollback)) carry them together |
| A later migration rebuilds `payments` | It must restart the identity above the highest `id`, as the utility does after migrating |
| `flyway clean` wipes `MODERN` | `spring.flyway.clean-disabled=true` |
| Server and utility start Flyway at the same time | Flyway locks its history table; the second one finds nothing to apply |
| Legacy mode on a never-migrated database | Flyway only creates the empty `MODERN` tables; `mode=legacy` never reads them ([`LegacyModeWithoutMigrationTest`](../src/test/java/com/workshop/loanservice/LegacyModeWithoutMigrationTest.java)) |

**Tests (S1, S2).**
- `FlywaySchemaTest`: on a fresh database, `MODERN` is at version 1, Hibernate `validate` passes, and `LEGACY` has no Flyway history table and is unchanged.
- [`SchemaConformanceTest`](../src/test/java/com/workshop/loanservice/persistence/SchemaConformanceTest.java): `V1` equals [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) apart from the approved changes.
- `MigrationSchemaVersionTest`: with an extra test-only `V2` applied, `--migrate` refuses to run and exits with 1.
- That Flyway runs before Hibernate's check, with our own factory beans, is confirmed by a test rather than assumed.

**Consequences.** No `schema.sql` is created. [`data/modern-schema/modern_tables.sql`](../data/modern-schema/modern_tables.sql) stays as the target documentation and is kept equal to `V1`. Later schema changes after cut-over are added as `V2…` files and reviewed like code.

**How to reverse it.** Remove the dependency and the `spring.flyway.*` settings, rename [`V1__create_modern_tables.sql`](../src/main/resources/db/migration/V1__create_modern_tables.sql) to `schema.sql`, and run it with a modern `DataSourceScriptDatabaseInitializer`. Entities, services and the migration utility (apart from its version check) don't change.

**Status.** Approved by the reviewer (Rakhitha), including running in every mode (open question 14). Recorded as [ADR-20](#adr-20).

### 4.2 Architecture decisions (ADR-01 to ADR-20)

Each entry is the decision, the alternatives considered and the reasoning, from [proposal section 6](architecture/00_MIGRATION_PROPOSAL.md#6-important-architectural-decisions-and-trade-offs).

### ADR-01

**Decision.** Use **two H2 data sources**, each with its own EntityManagerFactory, transaction manager and repository package

**Alternatives considered.** Put both schemas in one database behind one data source

**Why.** Task 1 asks for a second data source. Separate units make it impossible to mix legacy and modern entities by accident, and they match a real cut-over between two systems. Cost: two config classes and explicit transaction manager names.

### ADR-02

**Decision.** **Superseded by [ADR-18](#adr-18).** The earlier choice was to add modern code in new sibling packages (`modern.*`) and leave legacy files in place

**Alternatives considered.** —

**Why.** Replaced so that the final code has plain names; the legacy files now move unchanged into `legacy.*`

### ADR-03

**Decision.** **Migration reads and writes with `JdbcTemplate`** (batched), with the conversion rules in plain Java ([`LegacyValueParser`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyValueParser.java), [`LegacyCodeMapper`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyCodeMapper.java), [`PaymentIdAssigner`](../src/main/java/com/workshop/loanservice/migration/utility/PaymentIdAssigner.java)); entities and repositories serve the application only

**Alternatives considered.** (a) JPA repositories for reads and writes; (b) SQL `INSERT … SELECT` script; (c) Flyway

**Why.** JPA can't set an explicit value on a generated `id` (needed for DV2), and loading large volumes of payments (production data) as entities is slow. The rules stay unit-testable Java. Matches the repository name "jdbc-normalization". Flyway would add a library the workshop doesn't ask for. Cost: the SQL column lists are maintained by hand, and [`SchemaConformanceTest`](../src/test/java/com/workshop/loanservice/persistence/SchemaConformanceTest.java) and `MappingCoverageTest` guard them

### ADR-04

**Decision.** **Reject a bad row instead of guessing; roll back everything on a database error**; skip rows that already exist

**Alternatives considered.** Store defaults or partial rows; save points per row

**Why.** In finance data, a guessed value is worse than a reported gap, and it would break "amounts match". One transaction keeps the database consistent. Cost: one unexpected database error stops the whole migration, which is the safe choice.

### ADR-05

**Decision.** **Add `payments.payment_id VARCHAR(20) UNIQUE NOT NULL`** to the modern schema to keep `PMT_SEQ_NBR`, and **derive `id` from its number where possible** (otherwise a generated number). Approved; DV1 and DV2 in section 9C

**Alternatives considered.** Return the surrogate `id` as `paymentId`

**Why.** The API returns `paymentId:"PMT-2025120003"`. The target DDL has no column for it, but [`column_mappings.md`](../data/mappings/column_mappings.md) allows "legacy ID stored if needed". Without the column the response would change. **This is the only change to the target DDL (approved, DV1).** Deriving `id` keeps the old and new keys visibly linked; the change log records every row where that isn't possible (DV2).

### ADR-06

**Decision.** Store **`property_type` as the label the API shows today** (`"Single Family Residence"`, `"Condominium"`, `"Multi-Family Residence"`, `"Townhouse"`; all fit in `VARCHAR(30)`)

**Alternatives considered.** Store [`column_mappings.md`](../data/mappings/column_mappings.md)'s shorter `"Single Family"` and map it again in the service

**Why.** The mapping doc says "SFR→Single Family, … etc.", but the API returns "Single Family Residence". Storing the API label keeps the response identical with no second mapping table. **Needs review approval.** Approved by the reviewer (Rakhitha) as DV4. Not the ideal design: a future improvement is to store a code and look up the label in code (KL7)

### ADR-07

**Decision.** **Return typed values as they are: amounts at their column scale (ID1) and payments sorted by the real date (ID2)**, as owner-approved intentional differences ([proposal section 9B](architecture/00_MIGRATION_PROPOSAL.md#9b-approved-intentional-differences))

**Alternatives considered.** (a) Reproduce the legacy presentation: `originalAmount` at scale 0 and the text sort order, which keeps the bytes identical but keeps a defect and adds special rules; (b) `stripTrailingZeros()` on every amount, which would turn `142567.90` into `142567.9`

**Why.** Task 4 allows documented, justified differences with the same business meaning. ID1 changes only the decimals, not the value, and follows the target DDL. ID2 fixes wrong ordering across years. Both remove translation logic, as Task 3 asks. Cost: `originalAmount` shows `.00` in the golden comparison, which `allowed-differences.json` allows narrowly

### ADR-08

**Decision.** **Keep the existing error handling**: `RuntimeException` thrown and Spring's default error page, so not-found stays 500

**Alternatives considered.** Add a `@ControllerAdvice` that returns 404

**Why.** This was a review rule, and it keeps the API identical. A 500 for "not found" is a known weakness. Approved by the reviewer (Rakhitha): keep 500 now, because clients may depend on the current status and body, and changing it could break them. Recorded as a future improvement (KL3, KL4), not done in this migration.

### ADR-09

**Decision.** **Run the migration as a separate utility: the same jar and main class with `--migrate`**, no web server, exit 0/1; the server never migrates. H2 becomes file-based so both processes see the same data

**Alternatives considered.** (a) Run it inside server start-up (`ApplicationRunner`); (b) a separate Maven module or jar

**Why.** Task 2 asks for a "migration utility". A separate process keeps writes out of the serving process, gives a clear pass/fail exit code for automation, and makes every run a deliberate, logged event. Cost: an extra step before starting the server, and a file database instead of in-memory (tests stay in-memory)

### ADR-10

**Decision.** Use a **Jackson-based comparator in the test code** with categorized differences

**Alternatives considered.** JSONAssert only

**Why.** Both are on the test classpath already (Jackson ships with Spring Web, JSONAssert with `spring-boot-starter-test`). JSONAssert compares numbers by value, which would hide scale changes. We want to *see* them and classify them ([proposal section 7.3](architecture/00_MIGRATION_PROPOSAL.md#73-api-regression-harness)).

### ADR-11

**Decision.** **Record the golden files once, at S0, and never re-record them**

**Alternatives considered.** Re-record after each story

**Why.** The goldens are the "before" evidence. Re-recording would erase the regression signal. Any accepted difference goes into `allowed-differences.json` with a reason, and that file is reviewed.

### ADR-12

**Decision.** **No new dependencies, except Flyway ([ADR-20](#adr-20), approved).** Use JUnit 5, Spring Boot Test, `TestRestTemplate`, Jackson and Surefire, which the project already has

**Alternatives considered.** Testcontainers, REST Assured, JMH

**Why.** Review rule: use existing technologies. The only addition is `@Transactional`, `@EntityGraph` and similar annotations from libraries already on the classpath.

### ADR-13

**Decision.** **Back up with H2's built-in `SCRIPT TO` / `RUNSCRIPT FROM`**, with a verified manifest, written to `./backups/<run>/` (ignored by git). The `--migrate` utility backs up before any write and exits with 1 if the backup fails; a restore runs through `--migrate --app.backup.restore-from=<dir>`

**Alternatives considered.** Copy the database files; custom CSV export; no backup

**Why.** No new library, and it works the same for in-memory, file and server H2 databases. The output is readable SQL that can be reviewed. The manifest makes a restore checkable. Cost: one more utility step and backup files on disk. Approved by the reviewer (Rakhitha)

### ADR-14

**Decision.** **Put the abstraction at service level: a [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java) interface with legacy, modern and migration implementations.** The original `LoanService` is frozen and reached through a delegating adapter

**Alternatives considered.** (a) An `AbstractLoanService` base class; (b) `LoanService implements LoanOperations` (a one-line change); (c) an `ILoanService` name; (d) a data-access gateway under the service (the previous draft)

**Why.** Keeps the legacy logic unchanged, so the S0 baseline stays valid and `mode=legacy` is a trustworthy rollback (Rakhitha's proposal). An interface beats an abstract class here: there is no shared state or code, and extending a base class would force a change to `LoanService`. The adapter beats (b) because the legacy file stays identical apart from its package line ([ADR-18](#adr-18)), and the integrity test proves it. [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java) follows the Java and Spring naming style (`JdbcOperations`), where an `I` prefix isn't used. (d) would rewrite the internals of `LoanService`. Cost: conversion rules now exist twice, legacy in `LoanService` and modern in `service.LoanService`. The golden files and the parallel run check that the two match.

### ADR-15

**Decision.** **The implementation is chosen at startup by `app.loan-service.mode`. In `migration` mode the route is a single enum, [`MigrationRoute`](../src/main/java/com/workshop/loanservice/migration/parallelrun/MigrationRoute.java) (`LEGACY_ONLY`, `MODERN_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`), set in [`application.properties`](../src/main/resources/application.properties) and changeable at runtime** through [`MigrationAdminController`](../src/main/java/com/workshop/loanservice/migration/admin/MigrationAdminController.java) (registered only in that mode, off by default). Each request reads the route once. Calls run one after the other on the request thread

**Alternatives considered.** (a) Three independent toggles, which allow inconsistent combinations that must be validated; (b) read the route only at startup, which doesn't meet the bonus requirement to switch at runtime; (c) make [`MigrationLoanService`](../src/main/java/com/workshop/loanservice/migration/parallelrun/MigrationLoanService.java) the only bean in every mode, which takes away the clean `mode=modern` class choice; (d) Actuator `/refresh` with Spring Cloud, which adds libraries; (e) a JMX MBean, which is harder to demo and automate

**Why.** Rakhitha's design. Four named routes make invalid states impossible, in the properties file and through the controller, and they read like the cutover plan. The class choice stays a simple, auditable property, and runtime switching exists only where it's needed. No new libraries. Cost: after the final switch to `mode=modern`, rollback needs a restart. You can stay in migration mode on `MODERN_ONLY` until you're confident

### ADR-16

**Decision.** **The parallel run and its admin switch are a removable part of the `migration` package (`migration.parallelrun`, `migration.admin`) reached only on a loopback admin port, with no Spring Security.** Dependencies point inward only, and a test enforces it

**Alternatives considered.** (a) Mix the classes into `service` and `controller`, which is hard to remove cleanly; (b) Spring Security on `/admin/**`, which adds a library and changes response headers on `/api/**` (R1 risk); (c) Actuator management port, which adds a library

**Why.** The module isn't wanted in production, so removing it should only mean deleting files, and that's checked by a test and a rehearsal. A loopback port and the `Origin` and token checks keep it away from users with no new dependency. Cost: a second connector and a small filter, both removed with the module (steps documented in S6)

### ADR-17

**Decision.** **Benchmark on a generated, seeded dataset: legacy-format rows only, moved to modern by the same migration code, three schema variants, test-only, run on demand and only after all accuracy tests pass**

**Alternatives considered.** (a) Benchmark on the seed data, which is too small to measure anything; (b) generate the legacy and modern data separately, which risks different data on each side; (c) JMH, which adds a library ([ADR-12](#adr-12))

**Why.** Both sides hold the same data, the migration is tested at scale, and V2 separates the index effect from the type effect, so the result is honest. Cost: the numbers depend on the machine and on in-memory H2, so the comparison is relative, not a production capacity figure

### ADR-18

**Decision.** **Move the original classes unchanged into `legacy.*` and give the new code the plain names** (`service.LoanService`, `entity.*`, `repository.*`, `config.DataSourceConfig`)

**Alternatives considered.** (a) New code in a `modern` package, legacy left in place (the previous draft); (b) rename the new class (`DefaultLoanService`, `ModernLoanService`)

**Why.** The final code has no transition names, and Task 3's "update `LoanService.java`" is met literally. Cost: the move changes the `package` and `import` lines of frozen files, so the byte-level hash check becomes a normalized comparison with `main` ([`LegacyCodeIntegrityTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyCodeIntegrityTest.java)). The golden replay in `mode=legacy` straight after the move proves it is transparent. Two classes share the simple name `LoanService`; the new one has no `@Service` and is created as a named `@Bean`, and other code uses [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java)

### ADR-19

**Decision.** **One H2 database (`loandb`) with two schemas, `LEGACY` and `MODERN`, reached through two data sources** (assumption AS1, sections 1B and 4.3)

**Alternatives considered.** (a) Two separate databases, with H2 `CREATE LINKED TABLE` for the SQL comparison: more isolated, but H2-specific and fiddlier. (b) One data source for both: fails Task 1's "second data source"

**Why.** Task 1 requires a second *data source*; Task 2 ("script") and bonus B2 ("Write SQL queries that compare legacy vs. modern data") need SQL that reads both sides, which plain SQL can't do across two H2 databases. One database with two schemas meets both: plain cross-schema SQL, two data sources

### ADR-20

**Decision.** **Flyway manages the `MODERN` schema; the legacy seed scripts keep creating `LEGACY`; the data migration stays the Java `--migrate` utility** (full reasoning in section 1C)

**Alternatives considered.** (a) Plain `schema.sql` with our own run-once initializer. (b) Flyway Java migration that also copies the data. (c) Flyway for both schemas

**Why.** (a) is custom code that does Flyway's job without versioning. (b) would migrate inside server start-up, against [ADR-09](#adr-09). (c) would change how legacy is created (R2). Approved by the reviewer (Rakhitha)

### 4.3 Decisions made during implementation

| Story | Decision | Why |
|---|---|---|
| S1 | File database and run-once legacy seed moved forward from S2 to S1 | The seed may run only once on a file database |
| S3 | `--migrate` processes loans in legacy row order | Modern lists then follow the legacy order (R1) |
| S3B | Parallel-run metrics logged on reset and shutdown, not on a timer; admin I8 compares `LEGACY` with its state at server start | No timer thread; the `--migrate` backup belongs to another process |
| S4 | Per-story report folders not committed; only the baseline, golden files, `allowed-differences.json`, the S2 seed run and short summaries | Every build regenerates the reports under `target/`; failures are fixed instead (owner decision) |
| S4B | C15: text the API returns is stored exactly as legacy holds it (owner decision, option A) | Trimming and blank-to-`NULL` changed `""` to `null` in the API |
| S5 | C16: natural keys and references are stored exactly as legacy holds them (owner decision, option B) | Trimming them changed which record a padded ID finds |

## 5. Mapping rules (C1 to C16, from proposal section 3.5)

Source: [proposal section 3.5](architecture/00_MIGRATION_PROPOSAL.md#35-conformance-with-the-source-specifications).

| # | Source | What it says | How the plan applies it | Checked by |
|---|---|---|---|---|
| C1 | Mapping: common patterns 1 and 2 | Parse `MM/DD/YYYY` into `DATE` / `TIMESTAMP`; remove commas and parse into `DECIMAL` | [`LegacyValueParser`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyValueParser.java) (strict `MM/dd/uuuu`). A value that doesn't fit the column's precision and scale is rejected | Parser unit tests, expected-rows file |
| C2 | Mapping: `*_CRET_DT`, `*_UPDT_DT` into `TIMESTAMP` | A date-only string becomes a timestamp | Start of day (`00:00:00`), no time zone conversion. `updated_at` keeps the legacy value; there is no `@UpdateTimestamp` during migration | Expected-rows file |
| C3 | Mapping: status expansions | `ACT→ACTIVE`, `INA→INACTIVE`; `ACT/CLO/DFT/FRB`; `REG/EXT/PRT/PRE`; `PST/REV/NSF/PND`; product `ACT→true`, `INA→false` | [`LegacyCodeMapper`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyCodeMapper.java) holds exactly these tables. Any other code is rejected (cutover gate D3) | Mapper unit tests (every code) |
| C4 | Mapping: "Direct copy" for `PROD_TYP_CD`, `PROD_RT_TYP` | Not expanded | `LoanProduct.type` and `rateType` are plain `String` ([proposal section 3.3](architecture/00_MIGRATION_PROPOSAL.md#33-jpa-mapping-decisions)). `rate_type` gets a CHECK constraint (`FIXED`, `VARIABLE`; DV5), and the migration rejects any other value before insert; `type` stays unconstrained because the legacy comment says "etc." | Expected-rows file |
| C5 | Mapping: `PROP_TYP_CD` "SFR→Single Family, CND→Condominium, **etc.**" | Incomplete: `TWN` and `MFR` aren't defined | **M2 / [ADR-06](#adr-06)** decides the stored label | Approved (DV4) |
| C6 | Mapping: `PMT_SEQ_NBR → id` "legacy ID stored if needed" | The document allows keeping the legacy ID | **M1 / [ADR-05](#adr-05) / DV1, DV2**: `payments.payment_id` keeps the value; `id` takes its number where possible | Schema conformance test |
| C7 | Mapping: `BORR_SSN_ENCR` "Direct copy (re-encrypt recommended)" | Re-encryption is recommended, but the repo has no algorithm, key or format information | Copied **unchanged** into `ssn_hash`, so this PII is never lost (approved by Rakhitha). Re-encryption is not possible with what we have; it is **production blocker KL8**, to be closed before any production migration (R4) | Approved (KL8) |
| C8 | Mapping: pattern 5, ID resolution | Look up `borrowers.id` by `external_id`, `loan_products.id` by `code`, `loan_accounts.id` by `account_number` | Lookup maps in parent-first order; a reference that can't be resolved means an orphan, which is rejected ([proposal section 4.4](architecture/00_MIGRATION_PROPOSAL.md#44-migration-task-2)) | Migration tests |
| C9 | DDL: `NOT NULL` columns | For example `original_amount`, `origination_date`, `payments.type`, `payments.status`, `loan_products.rate_type` | A blank legacy value for a `NOT NULL` column rejects the row (gate D3). It is never replaced with a default | Edge-case tests (7.6) |
| C10 | DDL: `DEFAULT` values | `status 'ACTIVE'`, `delinquency_days 0`, `escrow_balance 0`, `late_fee 0`, `is_active TRUE`, `created_at/updated_at CURRENT_TIMESTAMP` | The migration **writes every column explicitly** and doesn't rely on defaults. A blank optional value stays `null`, so the API shows the same `null` as legacy (R1). Defaults only apply to rows inserted later, outside the migration | Expected-rows file, R1 goldens |
| C11 | DDL: `VARCHAR(n)` lengths and `UNIQUE` | For example `status VARCHAR(10)`, `external_id UNIQUE` | A value that is too long, or a duplicate natural key, rejects the row with a reason, so the batch never fails on a constraint | Edge-case tests |
| C12 | DDL: 3 foreign keys | `loan_accounts → borrowers / loan_products`, `payments → loan_accounts` | `@ManyToOne(optional = false)` with `@JoinColumn` on the same columns | Hibernate `validate`, conformance test |
| C13 | DDL: 6 indexes | `idx_borrowers_email`, `idx_borrowers_status`, `idx_loan_accounts_borrower`, `idx_loan_accounts_status`, `idx_payments_loan`, `idx_payments_date` | Copied into Flyway `db/migration/V1__create_modern_tables.sql` unchanged. `idx_payments_date` serves the payment sort by real date (ID2) | Conformance test (`INFORMATION_SCHEMA.INDEXES`) |
| C14 | DDL header: "Enum-like status fields with **CHECK constraints**" | The header promises CHECK constraints, but the DDL defines **none** | **M3** adds them in Flyway V1 on the 5 closed value lists (DV5) | Approved (DV5) |
| C15 | Mapping: text the API returns (found by the S4B benchmark) | The strict rules trimmed text and turned blanks into `NULL`. Legacy returns `''` and padded text exactly as stored, so the API changed: `email` and `employmentStatus` from `""` to `null`, a blank `propertyType` from `""` to `"Unknown"`. The seed data has no such values, so S0 to S4 could not see it | **Kept exactly as stored** (approved by Rakhitha, option A): no trim and no blank-to-`NULL` for `BORR_FST_NM`, `BORR_LST_NM`, `BORR_MID_INIT`, `BORR_CTY_NM`, `BORR_ST_CD`, `BORR_PH_NBR`, `BORR_EMAIL_ADDR`, `BORR_EMP_STAT`, `PROD_DESC_TXT`, `PROP_ADDR_LN1`, `PROP_CTY_NM`, `PROP_ST_CD`, `PROP_ZIP_CD`; a blank `PROP_TYP_CD` is stored as it is and every other value is still mapped (C5). Each blank or padded value gets a `KEPT_AS_STORED` change-log line so it can be reviewed and cleaned at source. D4 now compares the copied names exactly, so a padded master name stops the run. Columns the API does not return keep the C1 trim and blank-to-`NULL` rules | [`NullableFieldContractIT`](../src/test/java/com/workshop/loanservice/migration/utility/NullableFieldContractIT.java) (S4B): every nullable legacy column, in turn, set to `NULL`, `''`, whitespace and (API text) padded text on every row; migrated; then all endpoints called on the legacy and the modern service and compared. Only ID1/ID2 may differ; a `NOT NULL` column must give exactly its `MISSING_REQUIRED` rejections and a KL9/D4 column must stop the run |
| C16 | Mapping: natural keys and the references to them (Devin Review on S5) | The strict rules trimmed `BORR_ID`, `PROD_CD`, `LN_ACCT_NBR` and `PMT_SEQ_NBR` (logged `TRIMMED`), and treated keys that differ only by padding as duplicates. Legacy looks records up and joins them by the exact stored value, so a padded ID would answer differently in `mode=modern` | **Kept exactly as stored** (approved by Rakhitha, option B): keys and the references to them (`CDW_LN_ACCT.BORR_ID`, `CDW_LN_ACCT.PROD_CD`, `CDW_PMT_HIST.LN_ACCT_NBR`) are not trimmed; a padded value gets a `KEPT_AS_STORED` line. A padded key is its own record, as in legacy, not a duplicate. A reference that only matches its parent after trimming is an orphan and stops the run. A padded `PMT_SEQ_NBR` cannot derive its `id`, so it gets a logged `ID_GENERATED` | [`NullableFieldContractIT`](../src/test/java/com/workshop/loanservice/migration/utility/NullableFieldContractIT.java) (S5): pads each table's keys with their references, migrates, and compares every endpoint on legacy and modern for the padded and the trimmed ID; padding only a reference must give exactly its `ORPHAN_*` rejections. [`MigrationEdgeCaseIT`](../src/test/java/com/workshop/loanservice/migration/utility/MigrationEdgeCaseIT.java): `' B-10001'` migrates next to `B-10001` |

## 6. Deviations from the requirements (DV1 to DV5, copied)

Source: [proposal section 9C](architecture/00_MIGRATION_PROPOSAL.md#9c-deviations-from-the-requirements).

These are places where the plan does something other than what [`docs/MIGRATION_TASKS.md`](MIGRATION_TASKS.md), [`data/modern-schema/modern_tables.sql`](../data/modern-schema/modern_tables.sql) or [`data/mappings/column_mappings.md`](../data/mappings/column_mappings.md) literally says. Each one is approved and justified. S5 copies this section into `docs/DATA_SOURCE_MIGRATION_NOTES.md`, under "Deviations from the requirements".

| # | Requirement (as written) | What we do instead | Reasoning | Approved |
|---|---|---|---|---|
| DV1 | [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) has no column for the legacy payment ID; [`column_mappings.md`](../data/mappings/column_mappings.md): `PMT_SEQ_NBR → id`, "Auto-generated; legacy ID stored if needed" | Add `payments.payment_id VARCHAR(20) NOT NULL UNIQUE` holding the exact legacy value; the API returns it as `paymentId`. [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) is updated to match | The API returns `paymentId: "PMT-2025120003"` today (R1). The value has a text prefix, so it can't be stored in `id BIGINT`. Without a column it would be lost, and every payment ID in the API would change. The mapping's own wording ("legacy ID stored if needed") anticipates this. It also gives the migration a natural key for safe re-runs | Yes (owner) |
| DV2 | [`column_mappings.md`](../data/mappings/column_mappings.md): `id` is "Auto-generated" | `id` = the number in `PMT_SEQ_NBR` (`PMT-2025120001` becomes `2025120001`) when that number is valid and not taken; otherwise a generated number. Every generated one is logged (`ID_GENERATED`) | It keeps the old and new keys visibly linked for support and reconciliation, without depending on it: `payment_id` stays the source of truth. The ID sequence is restarted above the highest ID after the run, so later rows are auto-generated as the mapping says | Yes (owner) |
| DV3 | Task 3, step 1: "Update `LoanService.java` to use modern repositories instead of legacy repositories" | The original class is moved unchanged to `legacy.service.LoanService` (only `package`/`import` lines and `@Deprecated` change). A new `service.LoanService.java` uses the modern repositories | Editing the original would destroy the baseline we compare against and the rollback target (R2). The final `service/LoanService.java` reads the typed repositories, so the step's outcome is met. [`LegacyCodeIntegrityTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyCodeIntegrityTest.java) proves the original logic is unchanged | Yes (owner, [ADR-18](#adr-18)) |
| DV4 (M2) | [`column_mappings.md`](../data/mappings/column_mappings.md): `PROP_TYP_CD` → `property_type`, "Expand: SFR→Single Family, CND→Condominium, etc." | Store the labels the API returns today: `SFR` → "Single Family Residence", `CND` → "Condominium", `MFR` → "Multi-Family Residence", `TWN` → "Townhouse"; an empty code is stored as `NULL` and shown as "Unknown", as today; unknown codes are rejected and logged | The mapping's "Single Family" would change `propertyType` for 3 of the 5 seed loans (breaks R1), or force a label-to-label conversion in the service (against Task 3). The mapping's "etc." leaves `MFR` and `TWN` undefined, so the legacy labels are the only source. Not the ideal design; see KL7 | Yes (Rakhitha) |
| DV5 (M3) | [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) header: "Enum-like status fields with CHECK constraints", but the DDL defines none | Flyway V1 adds CHECK constraints on the 5 columns with a closed value list (tables below). The 3 open-ended columns get none. The migration rejects an unknown code before insert (logged as `REJECTED`), so a CHECK violation never aborts a run | Does what the specification says it intends, and protects the data at database level too, not only through the Java enums: a later script, data fix or other client can't store an invalid value. The open-ended columns are left alone because the sources say "etc." or give no list, so a constraint would reject valid real data. The lists match the specification but **can't be proven complete for production data**: real loan systems often also have statuses such as paid off, charged off or foreclosure, or failed payments. None are invented here. The R4 production rehearsal reveals any other code. Adding a value means updating the enum, [`LegacyCodeMapper`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyCodeMapper.java), the API label and a Flyway `V2` that changes the constraint | Yes (Rakhitha) |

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

Not deviations, but intentional output differences: ID1 and ID2 ([proposal section 9B](architecture/00_MIGRATION_PROPOSAL.md#9b-approved-intentional-differences)). Assumptions where the text is open: AS1 ([proposal section 1B](architecture/00_MIGRATION_PROPOSAL.md#1b-assumptions)).

## 7. Intentional differences (ID1, ID2, copied)

Source: [proposal section 9B](architecture/00_MIGRATION_PROPOSAL.md#9b-approved-intentional-differences).

Task 4 asks us to "Document any intentional differences (e.g., date format changes)", and its success criteria accept differences that are "documented and justified" as long as both data sources "produce the same business-meaningful results". The owner approved the two differences below. They are the **only** exceptions to R1. Each is listed in `allowed-differences.json` with a narrow rule, so any other difference still fails.

#### ID1: Amounts always have the decimal places of their column
| | |
|---|---|
| **Before (legacy)** | `"originalAmount": 285000`. Legacy builds `BigDecimal` from the source text, so the number of decimals depends on how the value was typed. Every `LN_ORIG_AMT` was stored without decimals (`"285,000"`), while other amounts have them (`271432.56`, `0.00`) |
| **After (modern)** | `"originalAmount": 285000.00`. Every amount comes back with the scale of its `DECIMAL` column: 2 for amounts, 3 for `interest_rate` |
| **Business meaning** | Identical: the same number. Financial amounts are normally shown with 2 decimals |
| **Justification** | [`modern_tables.sql`](../data/modern-schema/modern_tables.sql) defines amounts as `DECIMAL(12,2)` and `DECIMAL(10,2)`. Task 3 asks to "simplify the translation methods" and to have "no more string-to-type parsing", and recreating the legacy formatting would need a special rule for this one field. The output also becomes consistent: today the number of decimals depends on how a value happened to be typed |
| **Visible on seed data** | Yes: `originalAmount` on all 5 loans. No other field changes on the seed data |
| **Allowed rule** | `NUMERIC_SCALE_ONLY` on `$..originalAmount` (and on other amount and rate paths, if future data has text with fewer decimals): the values must be numerically equal, and only the scale may differ |
| **Verified by** | Golden comparison in `approved` mode; a test that pins every amount at its column scale; the parallel run classes it as an approved difference, not a discrepancy |
| **Consumer impact** | None for clients that read JSON numbers. Clients that compare the response as text would see `.00`, which the release notes announce |

#### ID2: Payment history sorted by the real date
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

## 8. Known limitations (KL3 to KL9, copied)

Source: [proposal section 9A](architecture/00_MIGRATION_PROPOSAL.md#9a-known-limitations-kept-for-contract-compatibility).

These are known weaknesses of the current API. Under R1 we **deliberately keep them** after the migration, so no consumer breaks. They are listed here so they can be presented in the final report. In S5 they are copied into `docs/DATA_SOURCE_MIGRATION_NOTES.md` under "Known limitations". Each one is pinned by a test, so it can only be changed on purpose.

KL1 (decimal places) and KL2 (payment order) were approved as intentional differences and moved to section 9B as ID1 and ID2. The remaining limitations keep their numbers.

#### Other behaviours kept under R1 (same treatment)
| # | Behaviour | Why it is a limitation | Recommended fix |
|---|---|---|---|
| KL3 | An unknown loan or borrower ID returns **HTTP 500** with Spring's default error body ([ADR-08](#adr-08)) | "Not found" should be 404, and a 500 looks like a server failure to monitoring | Future improvement, **not done now because it can break existing clients** that rely on the 500 status and body: a `@ControllerAdvice` that returns 404, released as a separate, versioned and announced contract change |
| KL4 | `GET /api/loans/{unknownId}/payments` returns **200 `[]`** instead of 404 | Callers can't tell "no payments" from "no such loan" | Same future improvement as KL3, and not done now for the same reason: clients may rely on the 200 `[]` |
| KL5 | `GET /api/borrowers` returns `"loans": null` for each borrower; `GET /api/borrowers/{id}` returns the loans | The same field has two meanings (not loaded vs empty) | Leave the field out of the list response, or always fill it, in a versioned contract |
| KL6 | Dates are returned as `MM/dd/yyyy` strings, not ISO-8601 | Depends on locale, and clients must parse it | ISO-8601 (`yyyy-MM-dd`) in a versioned contract |
| KL7 | `property_type` stores an English display label ("Single Family Residence") instead of a code (DV4, [ADR-06](#adr-06)) | Display text lives in the data: renaming a label means a data change, and the API can't be translated for other languages or locales | Store a stable code (`SFR`, or a meaningful code such as `SINGLE_FAMILY`), with a CHECK constraint or lookup table, and turn it into display text in code through an enum or Spring `MessageSource` lookup, so it can be translated per locale (internationalisation). Needs a Flyway `V2` that converts the stored labels to codes, plus a versioned API contract if the output text changes |
| KL8 | **Production blocker.** `ssn_hash` holds the legacy `BORR_SSN_ENCR` value copied unchanged (C7). The mapping recommends re-encryption, but nothing in the repo (code, POM, properties, docs or the history of `main` and `rakhitha/main`) says which algorithm or key was used, where the key is, or how to decrypt. The legacy code never reads the column. The seed values `ENC_XXX_001` to `ENC_XXX_005` don't look like real ciphertext, but that is an inference. The column is named "hash" while it holds the legacy value | SSN is critical PII. Re-encrypting needs the plaintext, so it needs the legacy key; dropping or transforming the value would lose data that can't be recovered. Kept unchanged on purpose (approved by Rakhitha): the migration copies it as opaque text, the expected-rows test checks it equals the legacy value for every borrower, and the change log, audit log and reports mask it | **Must be investigated and closed before a production migration.** With the owners of the legacy keys: confirm the format, algorithm and key location; decide between a keyed hash (HMAC, if the SSN is only used for matching) and managed-key encryption (if it must be read back, then also rename the column); run a reviewed one-off conversion job and a Flyway `V2`. Until KL8 is closed, the R4 production rehearsal can't start and there is no go-live |
| KL9 | **Production blocker: dropped data that cannot be recreated (approved by Rakhitha).** [`column_mappings.md`](../data/mappings/column_mappings.md) drops 4 legacy columns. Once `LEGACY` is retired they are gone for good, so each drop must be confirmed by the data owner before production; if a drop is a mistake, the modern schema must keep the column (Flyway `V2` plus a mapping change) before the production migration. **`BORR_REC_TYP`** (borrower record type; seed: `PRI` ×5): no modern column; any other value (for example a co-borrower) would lose a relationship the modern schema can't hold. **Stop check:** `--migrate` fails if any value other than `PRI` is found, until the business decides where it goes. **`CDW_LN_ACCT.BORR_FST_NM`, `BORR_LST_NM`** (copied borrower name): recreatable from the borrower FK only while they equal the master; today's API reads `borrowerName` from these copies. **Stop check (D4 made a hard stop):** `--migrate` fails on any copied name that differs from the borrower master. **`BORR_SSN_LST4`** (copied SSN last 4; seed values equal the phone suffix): cannot be recreated, because `ssn_hash` holds a value whose encryption is unknown (KL8). **Stop check:** closed together with KL8; the key owners confirm whether it is needed and whether the real value can be recovered. Until then the `LEGACY` schema is archived with a verified backup and never dropped |

**Report summary:** the migration fixes the **storage**: typed, normalized and with foreign keys. It deliberately keeps the **presentation** of the old contract. It also makes two approved, documented improvements (ID1, ID2, section 9B). KL3 to KL9 make up the list of further contract changes we recommend, each to be approved and released separately after the migration.

## 9. Production blockers

Both must be closed before the first production rehearsal (R4; [cut-over plan phase 0](architecture/06_PRODUCTION_CUTOVER_PLAN.md#3-phase-0-prerequisites-stop-if-any-is-open)).

| # | Blocker | Owner | Closed when |
|---|---|---|---|
| KL8 | `ssn_hash` holds the legacy `BORR_SSN_ENCR` value copied unchanged. The repository says nothing about the algorithm, the key or where the key is | Key owners (security) | The scheme is known and either confirmed as kept or re-encrypted by an approved process, with `BORR_SSN_LST4` (KL9) decided at the same time |
| KL9 | Four legacy columns are dropped and cannot be recreated once `LEGACY` is retired ([section 10](#10-dropped-data-kl9)) | Data owner | Each drop is confirmed in writing, or the column is kept (Flyway `V2` plus a mapping change) before the production migration |

## 10. Dropped data (KL9)

Once `LEGACY` is retired, these values are gone for good. If a drop turns out to be a mistake, it must be fixed before
production. `LEGACY` is never dropped until KL9 is closed and a verified archive exists.

| Legacy column | What it holds | Why it is dropped | Can it be recreated? | Stop check | Owner confirmation |
|---|---|---|---|---|---|
| `CDW_BORR_MSTR.BORR_REC_TYP` | Record type (`PRI` on every seed borrower) | [`column_mappings.md`](../data/mappings/column_mappings.md): "Not needed in modern schema" | Only while every value is `PRI` | `--migrate` stops on any other value (KL9-REC-TYPE) | Open |
| `CDW_LN_ACCT.BORR_FST_NM` | Copy of the borrower first name | Replaced by the borrower foreign key | Yes, from the borrower, while the copy equals the master | D4: `--migrate` stops on any exact difference (the API shows the copy) | Open |
| `CDW_LN_ACCT.BORR_LST_NM` | Copy of the borrower last name | As above | As above | D4, as above | Open |
| `CDW_LN_ACCT.BORR_SSN_LST4` | Copy of the SSN last 4 digits | Not in the modern schema | **No**: the SSN encryption is unknown (KL8). On the seed it equals the phone suffix (DQ-B1) | Closed with KL8 by the key owners | Open |

## 11. Data-quality baseline (DQ1)

The migration does not correct financial data. Findings in the source are copied unchanged, logged as `DATA_QUALITY`,
and must match this baseline exactly: DQ1 runs the same rules ([`DataQualityRules`](../src/main/java/com/workshop/loanservice/migration/utility/DataQualityRules.java)) on `LEGACY` before and on `MODERN`
after the migration, and any new or missing finding fails the run, so the migration cannot introduce a data-quality
issue. [`CleanMigrationGateIT`](../src/test/java/com/workshop/loanservice/migration/utility/CleanMigrationGateIT.java) accepts `DATA_QUALITY` lines only if they equal the baseline file.

| Rule | Meaning |
|---|---|
| DQ-P1 | Payment: principal + interest + escrow differs from the total |
| DQ-P2 | Payment: a late fee is not included in the total |
| DQ-P3 | Payment: received after the payment date |
| DQ-L1 | Loan: delinquency days on an active loan |
| DQ-B1 | Loan (source only, dropped column): `BORR_SSN_LST4` equals the borrower's phone suffix |

**Seed-data findings** ([`src/test/resources/migration/data-quality-baseline.csv`](../src/test/resources/migration/data-quality-baseline.csv), 11 lines):

| Table | Legacy key | Finding |
|---|---|---|
| `CDW_PMT_HIST` | `PMT-2025110001` | DQ-P1: principal+interest+escrow=1887.02 total=1487.02 |
| `CDW_PMT_HIST` | `PMT-2025110003` | DQ-P2: late_fee=47.50 not in total=1077.05 |
| `CDW_PMT_HIST` | `PMT-2025110003` | DQ-P3: received_date=2025-11-18 after payment_date=2025-11-01 |
| `CDW_PMT_HIST` | `PMT-2025120001` | DQ-P1: principal+interest+escrow=1887.02 total=1487.02 |
| `CDW_PMT_HIST` | `PMT-2025120003` | DQ-P3: received_date=2025-12-05 after payment_date=2025-12-01 |
| `CDW_LN_ACCT` | `LN-2018-00089` | DQ-L1: delinquency_days=15 on an ACTIVE loan |
| `CDW_LN_ACCT` | `LN-2019-00142` | DQ-B1: BORR_SSN_LST4 equals the phone suffix |
| `CDW_LN_ACCT` | `LN-2020-00398` | DQ-B1: BORR_SSN_LST4 equals the phone suffix |
| `CDW_LN_ACCT` | `LN-2018-00089` | DQ-B1: BORR_SSN_LST4 equals the phone suffix |
| `CDW_LN_ACCT` | `LN-2021-00567` | DQ-B1: BORR_SSN_LST4 equals the phone suffix |
| `CDW_LN_ACCT` | `LN-2017-00034` | DQ-B1: BORR_SSN_LST4 equals the phone suffix |

**Pre-check done during planning (copied from [proposal section 7.9](architecture/00_MIGRATION_PROPOSAL.md#79-pre-check-on-the-seed-data-done-during-planning)):**

A planning script, now committed as [`docs/seed-precheck/analyze_seed.py`](seed-precheck/analyze_seed.py) with its output in [`docs/seed-precheck/output.txt`](seed-precheck/output.txt), applied every planned rule to the unchanged [`data-legacy.sql`](../src/main/resources/data-legacy.sql): strict `MM/dd/yyyy` dates, amounts with commas and the modern precision and scale, integers, the code lists (DV5), the modern lengths and `NOT NULL` columns, duplicate natural keys, missing references, copied borrower names (D4) and the payment ID rule (DV2).

- **Migration result:** no rejected rows, no `TRIMMED`, `BLANK_TO_NULL` or `KEPT_AS_STORED` changes, no duplicates, no missing references, and the copied names match. I1 is 5/5/5/10. All 10 payment IDs are derivable; the payment identity must restart at `2025120006` (I9).
- **ID1:** only `originalAmount` changes scale, on all 5 loans (`285000` becomes `285000.00`). Every other API amount already has 2 decimals, and the interest rate has 3.
- **ID2:** no order difference on the seed data. The payments run from 11/01/2025 to 12/15/2025, within one year, and no loan has two payments on the same date.
- **Data-quality findings in the source (not migration errors, copied as is):**
  - `PMT-2025120001` and `PMT-2025110001`: principal + interest + escrow = 1,887.02, but the total is 1,487.02 (400.00 apart);
  - `PMT-2025110003`: the 47.50 late fee isn't included in the 1,077.05 total;
  - every `BORR_SSN_LST4` equals the last 4 digits of the borrower's phone number (a dropped column, but it suggests synthetic or unreliable data).

  - `PMT-2025120003` and `PMT-2025110003`: received after the payment date (DQ-P3); `LN-2018-00089`: 15 delinquency days while active (DQ-L1). Both are plausible business cases, recorded for review.

  The migration does not correct financial data; such findings are reported, not fixed. These findings are the **data-quality baseline** that S5 copies into the notes. DQ1 proves the migration adds none, and [`CleanMigrationGateIT`](../src/test/java/com/workshop/loanservice/migration/utility/CleanMigrationGateIT.java) accepts `DATA_QUALITY` lines only if they match this baseline exactly.

**Test data rule:** all valid test data, including the seed and the S4B generated data, must migrate with zero
rejections and add no finding. Only tests that plant invalid rows may have rejections, and they assert exactly which.

## 12. Rejection policy (R4)

- A row with an invalid value, a missing required field, an orphaned reference or a duplicate natural key is rejected,
  never guessed at ([ADR-04](#adr-04)), and listed in the report with its table, key, column, value and reason.
- **Operational records** (active loans, their borrowers, products and payments) must never be rejected: any such
  rejection fails the run and blocks go-live.
- Non-operational records may be rejected only with an approved category, `DUPLICATE`, `INCOMPLETE_INACTIVE` or
  `OBSOLETE`, and an approver (`app.migration.approved-rejections`, checked by I7).
- Rejected rows stay in `LEGACY` and in the backup.
- For production, rehearsal runs on a copy of production data repeat until a run is flawless; the real run must be
  flawless too, or the backup is restored and there is no go-live.

## 13. Patterns used

| Pattern | Where |
|---|---|
| Strangler with a stable interface | [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java), implemented by [`LegacyLoanServiceAdapter`](../src/main/java/com/workshop/loanservice/legacy/service/LegacyLoanServiceAdapter.java), `service.LoanService` and [`MigrationLoanService`](../src/main/java/com/workshop/loanservice/migration/parallelrun/MigrationLoanService.java) |
| Adapter, frozen legacy code | [`LegacyLoanServiceAdapter`](../src/main/java/com/workshop/loanservice/legacy/service/LegacyLoanServiceAdapter.java) passes calls to the untouched `legacy.service.LoanService` (R2, [`LegacyCodeIntegrityTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyCodeIntegrityTest.java)) |
| Two data sources, one database | [`DataSourceConfig`](../src/main/java/com/workshop/loanservice/config/DataSourceConfig.java) (primary, `MODERN`) and [`LegacyDataSourceConfig`](../src/main/java/com/workshop/loanservice/legacy/config/LegacyDataSourceConfig.java) (`LEGACY`), each with its own `EntityManagerFactory` and transaction manager |
| Versioned schema | Flyway `V1` on `MODERN` only (TD1) |
| Batch ETL with reject, not guess | [`LegacyToModernMigrationService`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyToModernMigrationService.java) with [`LegacyValueParser`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyValueParser.java), [`LegacyCodeMapper`](../src/main/java/com/workshop/loanservice/migration/utility/LegacyCodeMapper.java), [`RowContext`](../src/main/java/com/workshop/loanservice/migration/utility/RowContext.java), one transaction |
| Verified backup before write | [`DatabaseBackupService`](../src/main/java/com/workshop/loanservice/migration/utility/DatabaseBackupService.java) (H2 `SCRIPT TO` plus manifest), restore through `--migrate --app.backup.restore-from=` |
| Reconciliation | [`MigrationReconciliation`](../src/main/java/com/workshop/loanservice/migration/utility/MigrationReconciliation.java) and [`reconciliation.sql`](../src/main/resources/migration/sql/reconciliation.sql) (I1–I11, DQ1) |
| Golden master / approval testing | `regression.*`, golden files recorded once in S0, `allowed-differences.json` (ID1, ID2 only) |
| Parallel run (dark launch) | `mode=migration`, 4 routes, [`ParallelRunComparator`](../src/main/java/com/workshop/loanservice/migration/parallelrun/ParallelRunComparator.java), `MIGRATION_DISCREPANCY` logs (R3) |
| Removable module | Everything migration-only, code, tests and resources, under the four `migration` folders; [`MigrationBoundaryTest`](../src/test/java/com/workshop/loanservice/migration/MigrationBoundaryTest.java) |

## 14. How to run

```bash
./mvnw verify                                   # full suite (unit and integration)
./mvnw verify -Pperformance                     # plus the S4B benchmark (report in target/perf/)
./mvnw -DskipTests package
java -jar target/loan-service-1.0.0.jar --migrate          # backup, migrate, checks, report; exit 0 or 1
java -jar target/loan-service-1.0.0.jar                    # serves mode=modern (the default)
java -jar target/loan-service-1.0.0.jar --app.loan-service.mode=legacy      # rollback
java -jar target/loan-service-1.0.0.jar --app.loan-service.mode=migration \
     --app.loan-service.runtime-switch.enabled=true         # parallel run, admin page http://localhost:8081/admin/admin.html
java -jar target/loan-service-1.0.0.jar --migrate --app.backup.restore-from=./backups/<run>   # restore
```

All paths are relative to the folder the jar is started from.

### 14.1 Starting from an empty database (today)

```bash
rm -rf data/db                                             # reset: the only way to reseed
java -jar target/loan-service-1.0.0.jar --migrate          # seeds LEGACY, then migrates it to MODERN
java -jar target/loan-service-1.0.0.jar                    # mode=modern serves the migrated data
```

Every start, including `--migrate`, opens the H2 file `./data/db/loandb` and creates it if it is missing. Then:

1. **Legacy seed, first start only.** [`LegacySeedInitializer`](../src/main/java/com/workshop/loanservice/legacy/config/LegacySeedInitializer.java) runs the unchanged [`schema-legacy.sql`](../src/main/resources/schema-legacy.sql) and
   [`data-legacy.sql`](../src/main/resources/data-legacy.sql) only while the `LEGACY` schema has no tables. Later starts skip it, so restarting never adds
   duplicate rows or fails, and `LEGACY` is never written again. If a first start fails after the tables are created,
   `LEGACY` is left half-seeded and is not repaired: delete `./data/db/` and start again.
2. **Modern schema.** Flyway creates or upgrades `MODERN` (V1). It starts empty; only `--migrate` fills it.
3. `mode=modern` refuses to start while `MODERN` is empty and says to run `--migrate` or use `mode=legacy`.

Checked on a clean folder with the packaged jar: the first `--migrate` seeded and migrated 5/5/5/10 rows (exit 0);
a second `--migrate` read the same 5/5/5/10 rows, inserted nothing (all `already_migrated`) and exited 0; the modern
server then served `GET /api/loans` with HTTP 200.

### 14.2 What `--migrate` does

`--migrate` is a separate process: it runs the migration, then exits. The server never migrates
(`app.migration.enabled=false`).

1. Checks that the `MODERN` schema is at the expected Flyway version, and Hibernate validates the modern tables
   (skipped only for a restore, so a damaged table can be restored).
2. **Backs up `LEGACY` and `MODERN`** to `./backups/<run>/` (`legacy.sql`, `modern.sql`, `manifest.json` with
   checksums) and verifies the backup. Nothing is written without a verified backup.
3. Reads the legacy rows in legacy row order, parses them with the strict rules (C1 to C16) and maps codes to enums.
4. Inserts the rows that are not already in `MODERN`, in one transaction; rows already migrated are counted as
   `already_migrated`.
5. Runs every check (KL9, D4, I1 to I11, DQ1). Any failure, operational rejection or unapproved rejection (R4) rolls
   back everything and exits 1.
6. Commits and writes the report to `./migration-reports/<run>/` (a committed example is the
   [seed run](test-reports/02-migration/seed-run)): `migration-report.json` (counts per table, checks,
   rejections), `migration-changes.csv` (every logged change), `migration.log` and `backup-manifest.json`. The START
   and END of every run go to `./logs/migration-audit.log`, which is never rotated or deleted.

**Exit codes:** 0 = committed, 1 = nothing committed (the reason is in the report and the log).

**Re-runs** are safe: a second run inserts only legacy rows not yet in `MODERN`, and the checks run again over all
rows.
A legacy row updated since the last run fails I6, so the run rolls back; after a rollback to legacy, `MODERN` is
emptied and migrated again ([section 17.2](#172-step-1-the-rollback-window-and-re-migration)).

**Restore** (`--migrate --app.backup.restore-from=./backups/<run>`) puts `MODERN` back to that verified backup
instead of migrating; `LEGACY` is never written, so it needs no restore. The settings are in [`src/main/resources/migration/migration.properties`](../src/main/resources/migration/migration.properties).

### 14.3 Starting from an empty database after the removal

Once the migration code and `LEGACY` are removed ([section 17](#17-production-removal-and-retention)), there is nothing to migrate from. A new database then
gets its data directly in the modern schema:

- **Dev and test:** Flyway creates the schema as today. [`src/test/resources/golden/modern-seed-data.sql`](../src/test/resources/golden/modern-seed-data.sql) (the exact
  `--migrate` output for the seed, kept equal to it by a test) moves to the main resources as a Flyway script that is
  loaded only outside production, for example `db/dev-seed/V2__dev_seed.sql` on a dev-only Flyway location.
- **Production:** never seeded. It keeps the migrated data, and restores come from the normal database backups.

### 14.4 Switching the data source at runtime (parallel run)

`mode=migration` serves every request through one of four routes, and the route can be changed while the server runs,
with no restart. Use it after `--migrate`, for the parallel run ([cut-over plan phase 4](architecture/06_PRODUCTION_CUTOVER_PLAN.md#7-phase-4-parallel-run-in-production)). Every route returns the
response of one side, unchanged; the routes that call both sides compare them.

| Route | Calls | Returns | Use |
|---|---|---|---|
| `LEGACY_ONLY` (start) | legacy | legacy | Starting point and instant rollback |
| `BOTH_RETURN_LEGACY` | both | legacy | Shadow run: callers get legacy, modern is compared |
| `BOTH_RETURN_MODERN` | both | modern | Callers get modern, legacy is still compared |
| `MODERN_ONLY` | modern | modern | Last step before `mode=modern` |

**1. Start the server with the switch turned on:**

```bash
java -jar target/loan-service-1.0.0.jar --app.loan-service.mode=migration \
     --app.loan-service.runtime-switch.enabled=true
```

The API stays on port 8080. The admin page and its API open on `127.0.0.1:8081` only: the API is not served on 8081
and the admin paths are not served on 8080 (both 404). Without `runtime-switch.enabled=true` the route is fixed at
the startup value (`app.loan-service.migration.route`, default `LEGACY_ONLY`) and port 8081 stays closed.

**2. Get the token.** The server prints a new random token at every start, once, as a `WARN` line:

```
Migration admin token (needed on the admin page): 745ba964f3c9a20e3a47600702586574
```

Every change (`POST`) needs it, plus an `Origin` of `http://127.0.0.1:8081` or `http://localhost:8081`. Anything
else gets 403 and is written to the audit log. Reading (`GET`) needs no token.

**3a. Switch on the admin page:** open `http://127.0.0.1:8081/admin/admin.html` on the server itself, paste the token
and click a route. The page also shows the metrics, the integrity checks and the last 50 audit entries.

**3b. Or switch with `curl`** (on the server; `T` is the token):

```bash
curl http://127.0.0.1:8081/admin/loan-service/route                       # current route and the four routes
curl -H "Origin: http://127.0.0.1:8081" -d "route=BOTH_RETURN_LEGACY&token=$T" \
     http://127.0.0.1:8081/admin/loan-service/route                       # switch; returns the new route
curl http://127.0.0.1:8081/admin/loan-service/metrics                     # mismatches, errors, timings per route
curl -H "Origin: http://127.0.0.1:8081" -d "token=$T" http://127.0.0.1:8081/admin/loan-service/metrics/reset
curl -H "Origin: http://127.0.0.1:8081" -d "token=$T" http://127.0.0.1:8081/admin/integrity/run   # KL9, D4, I1-I11, DQ1
curl http://127.0.0.1:8081/admin/audit                                    # last 50 admin actions
```

An unknown route name gets 400 and changes nothing.

**4. Watch the comparison.** On the routes that call both sides:
- an unapproved difference is an `ERROR` line from the logger `MIGRATION_DISCREPANCY` with `op`, `key`, `route`,
  `path`, both values (masked where sensitive) and its `category`, counted in `mismatches`;
- a different outcome (one side throws and the other doesn't, or they throw different errors) is an `ERROR` line with
  `category=OUTCOME_CHANGED`. The caller still gets the returned side's response or error unchanged;
- any `ERROR` line from `MIGRATION_DISCREPANCY` is a stop (R3);
- an approved ID1/ID2 difference is an `INFO` line with `APPROVED_DIFFERENCE` and its rule, counted as
  `approvedDifferences`, for example
  `APPROVED_DIFFERENCE op=getLoanById key=LN-2019-00142 route=BOTH_RETURN_LEGACY rule=ID1 path=$.originalAmount legacy=285000 modern=285000.00`;
- the metrics (calls, errors, min/avg/p95/max in ms per side and operation) are also logged on reset and at shutdown.

The integrity run reads both schemas and writes nothing; 409 means a run is already in progress.

**5. Roll back.** Switch to `LEGACY_ONLY` (or `BOTH_RETURN_LEGACY`): the next request is answered by legacy. A restart
also returns to the startup route, because the route is held in memory. To leave the parallel run, restart with
`mode=legacy` (rollback) or `mode=modern` (cut-over); both close port 8081.

**Audit.** Every route change, metrics reset, integrity run and rejected attempt is written with the caller address
to `./logs/migration-audit.log` (never rotated) and shown at `/admin/audit`.

Checked on the packaged jar after `--migrate` on the seed: every command above, the 403 without `Origin`, the 400
for an unknown route, the 404s across the two ports, and the `APPROVED_DIFFERENCE` line for one loan read on
`BOTH_RETURN_LEGACY`.

## 15. Evidence

| Evidence | Where |
|---|---|
| API baseline ("before"), recorded once | [`docs/test-reports/00-baseline/`](test-reports/00-baseline), [`src/test/resources/golden/`](../src/test/resources/golden) |
| Approved differences | [`src/test/resources/golden/allowed-differences.json`](../src/test/resources/golden/allowed-differences.json) (ID1, ID2) |
| Seed migration run | [`docs/test-reports/02-migration/seed-run/`](test-reports/02-migration/seed-run) |
| Final regression in every mode | [`docs/test-reports/04-final/README.md`](test-reports/04-final/README.md) |
| Performance | [`docs/test-reports/04b-performance/README.md`](test-reports/04b-performance/README.md) |
| Final report and removal check | [`docs/test-reports/05-final/README.md`](test-reports/05-final/README.md) |
| Per-build reports (payloads, diffs) | Regenerated under `target/api-comparison/` by every build, not committed |

## 16. Performance (S4B)

Small tier (1,000 borrowers, 2,000 loans, 24,000 payments). Times in milliseconds (ms), median of 30 runs:

| Operation | Legacy | Legacy + indexes | Modern |
|---|---|---|---|
| Payments in a 30-day date range | 11.55 | 11.58 | 1.03 |
| Payments for one loan (API) | 2.95 | 0.37 | 0.99 |
| One loan (API) | 0.35 | 0.25 | 0.86 |
| All loans (API) | 4.72 | 4.39 | 9.05 |

Typed dates make date queries about 11x faster; modern storage is about 15% smaller for payments and 31% for loans.
Single-record and list reads on modern are slower, by about 0.5 ms per call and 4 ms on the full list, because the
borrower and product are loaded as entities.

**Recommendations:**
- use fetch joins or DTO projections for the modern single-record and list reads, re-checked against the golden regression;
- time a production-volume rehearsal (`-Dapp.perf.scale=medium` or a copy of production) before planning the cut-over window.

## 17. Production removal and retention

**Documented only (S6); nothing is deleted in this exercise.** The `migration` package, the `legacy` code, the
`LEGACY` schema, the reports, logs and backups all stay. In production the order is: step 0 (the migration gate), the
cut-over ([`docs/architecture/06_PRODUCTION_CUTOVER_PLAN.md`](architecture/06_PRODUCTION_CUTOVER_PLAN.md), phases 1 to 5), step 1 (the rollback window, with the
migration code and legacy both kept) and, once the window is closed, step 2 (remove the migration code) followed by
step 3 (retire legacy). The retention rules (17.5) apply from the first rehearsal on.

**The migration code is kept as long as a rollback to legacy is possible.** A rollback means going back to the old
behaviour: legacy is the system of record again, and its tables can get new rows and updates. Going forward again
then needs a new migration from the current legacy data, so the migration code can only be removed together with the
rollback path.

| Step | When | Who signs | Cut-over plan |
|---|---|---|---|
| 0. Production migration gate (R4) | Before the cut-over | Approver, data owner, key owners | [Phases 0](architecture/06_PRODUCTION_CUTOVER_PLAN.md#3-phase-0-prerequisites-stop-if-any-is-open) to [2](architecture/06_PRODUCTION_CUTOVER_PLAN.md#5-phase-2-pre-production-validation-on-the-flawless-rehearsal) |
| 1. Rollback window | From `mode=modern` until the approver closes the window; nothing is removed | Approver (for any rollback) | [Phase 5](architecture/06_PRODUCTION_CUTOVER_PLAN.md#8-phase-5-modemodern-and-hypercare), [rollback L4](architecture/06_PRODUCTION_CUTOVER_PLAN.md#10-rollback-summary) |
| 2. Remove the migration code | The rollback window is closed, KL9 is closed and `LEGACY` is archived | Approver | [Phase 6.1](architecture/06_PRODUCTION_CUTOVER_PLAN.md#9-phase-6-close-out) |
| 3. Retire legacy | Right after step 2 | Approver | [Phase 6.3](architecture/06_PRODUCTION_CUTOVER_PLAN.md#9-phase-6-close-out) |

### 17.1 Step 0: production migration gate (R4)

1. **Close the production blockers** ([section 9](#9-production-blockers)): KL8 (SSN encryption) with the key owners, and KL9 (dropped data
   that cannot be recreated, [section 10](#10-dropped-data-kl9)) with the data owner. A drop made by mistake is fixed with a Flyway `V2` and a
   mapping change before the first rehearsal.
2. **Suggested: retention purge.** Purge legacy data whose retention period has expired, in the legacy system under
   its own approved retention process with a backup first. Never with the migration utility, which doesn't write to
   legacy (I8). Less irrelevant old data means a faster migration and fewer rejections to review.
3. **Rehearse on a copy of production** in a non-production environment: `--migrate` ([section 14.2](#142-what---migrate-does)). For every
   error, rejection or change-log line: fix the mapping or the data at the source, or record an approved decision
   (R4 rejection policy, [section 12](#12-rejection-policy-r4)). Repeat until a run is flawless: exit 0, no rejections, I1 to I11 and DQ1 pass,
   and every `ID_GENERATED`, `BLANK_TO_NULL`, `TRIMMED` and `KEPT_AS_STORED` line reviewed and accepted.
4. **Parallel run on that copy** (`mode=migration`, all four routes) with zero `MIGRATION_DISCREPANCY` errors (R3).
5. **Performance:** run the S4B benchmark ([section 16](#16-performance-s4b)) in the same rehearsal environment and size the cut-over window
   from the rehearsal timings.
6. **Cut-over day:** the real run must be flawless too. Any error means restore from the backup (L2) and no go-live.
7. Archive every rehearsal's evidence (17.5).

### 17.2 Step 1: the rollback window and re-migration

Everything stays during the window: the four migration folders, `--migrate`, `mode=migration`, the legacy code,
`LEGACY`, and the backup taken by the cut-over `--migrate` before it wrote anything (its `MODERN` is empty).

**After a rollback to legacy (L3) for any reason, `MODERN` is treated as flawed.** It is not reused or patched; it is
emptied and migrated again from the current legacy data:

1. Serve from `mode=legacy` (L3). Find and fix the cause (mapping, modern service, or legacy data at the source), with
   a test that fails without the fix, in a new build.
2. Empty `MODERN` by restoring the cut-over run's pre-migration backup:
   `java -jar target/loan-service-1.0.0.jar --migrate --app.backup.restore-from=./backups/<cut-over-run>`. The
   `RESTORED MODERN` audit line must show every count as 0. Only `MODERN` is replaced; `LEGACY` is never written.
   `mode=modern` refuses to start on the empty `MODERN`, so it can't be served by mistake.
3. Go through step 0 again from the rehearsal (17.1, items 3 to 7) on a new copy of production, then the cut-over plan
   from phase 3: a flawless production `--migrate`, the parallel run with zero discrepancies (R3), GO / NO-GO 2 and
   `mode=modern`. The new cut-over run's backup becomes the starting point for any later rollback.

**Why not rerun `--migrate` over the old `MODERN`:** a re-run only inserts legacy rows that aren't in `MODERN` yet. A
legacy row updated since the last run fails I6 (and I2 for amounts), so the run rolls back and exits 1.

Checked on the packaged jar, after `--migrate` on the seed, by updating one loan balance and adding one payment in
`LEGACY`:
- a plain re-run failed I2 and I6, rolled back and exited 1;
- restoring the pre-migration backup reported counts of 0 for all four tables;
- a fresh `--migrate` then committed (exit 0) with 11 payments and the new balance of 250000.00.

### 17.3 Step 2: remove the migration code

Only when the approver closes the rollback window, KL9 is closed and `LEGACY` has been archived with a verified backup
(17.5). Not before: without the migration code, a rollback could never be followed by a re-migration (17.2).


**Backed by the S5 removal check** ([`docs/test-reports/05-final/README.md`](test-reports/05-final/README.md)): deleting only the four folders compiled,
passed the suite (58 unit, 41 integration tests), kept the legacy replay exact and the modern regression ID1-only, and
the jar refused `mode=migration`, exited 1 on `--migrate` and kept port 8081 closed.

1. Tag the release that ran the cut-over; it is the redeploy fallback (L3).
2. Copy [`src/main/resources/migration/sql/reconciliation.sql`](../src/main/resources/migration/sql/reconciliation.sql) to `docs/reconciliation.sql`: the queries behind the
   checks stay readable for audit.
3. Delete the four folders in one change: [`src/main/java/com/workshop/loanservice/migration`](../src/main/java/com/workshop/loanservice/migration),
   [`src/main/resources/migration`](../src/main/resources/migration), [`src/test/java/com/workshop/loanservice/migration`](../src/test/java/com/workshop/loanservice/migration) and
   [`src/test/resources/migration`](../src/test/resources/migration). [`MigrationBoundaryTest`](../src/test/java/com/workshop/loanservice/migration/MigrationBoundaryTest.java) guarantees nothing outside them uses them.
4. In the same change, remove what only made sense during the migration:
   - the `MIGRATION` value of [`LoanServiceMode`](../src/main/java/com/workshop/loanservice/config/LoanServiceMode.java) and its branch in [`LoanServiceSelectionConfig`](../src/main/java/com/workshop/loanservice/config/LoanServiceSelectionConfig.java);
   - `migration` in the [`DataSourceConfig`](../src/main/java/com/workshop/loanservice/config/DataSourceConfig.java) validation rule (it then validates in `mode=modern` only);
   - `withMigrationEnabled` in [`LoanServiceApplication`](../src/main/java/com/workshop/loanservice/LoanServiceApplication.java) and the `fail-on-empty-modern` switch it sets;
   - the `spring.config.import=optional:classpath:migration/migration.properties` line in [`application.properties`](../src/main/resources/application.properties).
   
   **Keep** the `--migrate` branch of [`LoanServiceApplication`](../src/main/java/com/workshop/loanservice/LoanServiceApplication.java), which exits 1 ("this build has no migration utility"):
   without it, a leftover `--migrate` in a script would start the web server instead of failing.
5. **Keep** [`src/test/resources/golden/modern-seed-data.sql`](../src/test/resources/golden/modern-seed-data.sql): [`ModernApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ModernApiRegressionIT.java) loads it, and it becomes the
   source of the dev seed after step 3 ([section 14.3](#143-starting-from-an-empty-database-after-the-removal)).
6. Check: `./mvnw clean verify` passes; [`ModernApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ModernApiRegressionIT.java) (`mode=modern`) differs only by ID1/ID2;
   [`ApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ApiRegressionIT.java) (`mode=legacy`) is still exact; `mode=migration` fails startup; port 8081 is not opened;
   `--migrate` exits 1. Expected diff: the four folders, the four items above and `docs/`.
7. Record the change in [`docs/CHANGELOG.md`](CHANGELOG.md).

### 17.4 Step 3: retire legacy

Right after step 2, as its own change, under the same conditions (rollback window closed, KL9 closed, `LEGACY`
archived with a verified backup, 17.5).

1. Remove the legacy code: `legacy.*` (the 12 `@Deprecated` classes, including [`LegacyDataSourceConfig`](../src/main/java/com/workshop/loanservice/legacy/config/LegacyDataSourceConfig.java) and
   [`LegacySeedInitializer`](../src/main/java/com/workshop/loanservice/legacy/config/LegacySeedInitializer.java)), [`schema-legacy.sql`](../src/main/resources/schema-legacy.sql), [`data-legacy.sql`](../src/main/resources/data-legacy.sql) and the `app.datasource.legacy.*` properties.
2. Remove the mode switch: [`LoanServiceMode`](../src/main/java/com/workshop/loanservice/config/LoanServiceMode.java), [`LoanServiceSelectionConfig`](../src/main/java/com/workshop/loanservice/config/LoanServiceSelectionConfig.java) and `app.loan-service.mode`; the modern
   `service.LoanService` becomes the only [`LoanOperations`](../src/main/java/com/workshop/loanservice/service/LoanOperations.java) bean, and the empty-database startup check moves with it.
3. Remove the legacy-only tests: [`LegacyModeWithoutMigrationTest`](../src/test/java/com/workshop/loanservice/LegacyModeWithoutMigrationTest.java), [`LegacyBoundaryTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyBoundaryTest.java), [`LegacyCodeIntegrityTest`](../src/test/java/com/workshop/loanservice/integrity/LegacyCodeIntegrityTest.java)
   with `golden/legacy-integrity*.sha256`, [`LegacyPathWiringTest`](../src/test/java/com/workshop/loanservice/legacy/LegacyPathWiringTest.java), [`LegacyAdapterDelegationTest`](../src/test/java/com/workshop/loanservice/legacy/service/LegacyAdapterDelegationTest.java),
   [`LegacyDataBaselineIT`](../src/test/java/com/workshop/loanservice/regression/LegacyDataBaselineIT.java) and [`ApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ApiRegressionIT.java) (the legacy replay); update [`Task5ConfigurationTest`](../src/test/java/com/workshop/loanservice/config/Task5ConfigurationTest.java) and the
   `mode=legacy` default in [`application-test.properties`](../src/test/resources/application-test.properties).
4. **Keep** the golden API files and `allowed-differences.json`: [`ModernApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ModernApiRegressionIT.java) still compares modern with
   the S0 "before" on every build, so the contract stays guarded with legacy gone.
5. Seed new dev and test databases from the modern seed script ([section 14.3](#143-starting-from-an-empty-database-after-the-removal)); production is never seeded.
6. Drop the `LEGACY` schema. Never before the archive is verified, never while KL9 is open.
7. Check: `./mvnw clean verify` passes and [`ModernApiRegressionIT`](../src/test/java/com/workshop/loanservice/regression/ModernApiRegressionIT.java) differs only by ID1/ID2. This reaches the final
   architecture ([`docs/architecture/03_FINAL_ARCHITECTURE.md`](architecture/03_FINAL_ARCHITECTURE.md)). Record it in [`docs/CHANGELOG.md`](CHANGELOG.md).

### 17.5 Retention

Nothing below is ever deleted by the application. The audit log is never rotated.

| Evidence | Where | Rule |
|---|---|---|
| API baseline (the "before") and golden files | [`docs/test-reports/00-baseline/`](test-reports/00-baseline), [`src/test/resources/golden/`](../src/test/resources/golden) | In git. Never deleted or re-recorded, also after steps 1 and 2 |
| Committed summaries | [`docs/test-reports/02-migration/seed-run/`](test-reports/02-migration/seed-run), `04-final/`, `04b-performance/`, `05-final/`, [`docs/stories/`](stories), this file, [`docs/CHANGELOG.md`](CHANGELOG.md) | In git, kept |
| Per-build reports (payloads, diffs, JUnit XML) | `target/` | Regenerated by every build, not committed (evidence policy, S4). Archive the release build's copy with the release |
| Rehearsal and production run evidence | `migration-reports/<run>/` (report, change log, `migration.log`, backup manifest), `backups/<run>/` with manifests, `logs/migration-audit.log` | Not in git ([`.gitignore`](../.gitignore)): they hold production data, and the backups are unmasked. Archive every run to the release's access-controlled evidence store |
| Parallel-run evidence | `MIGRATION_DISCREPANCY` and [`ParallelRunMetrics`](../src/main/java/com/workshop/loanservice/migration/parallelrun/ParallelRunMetrics.java) log lines | Archive with the release: they are the evidence for GO / NO-GO 2 |
| Cut-over pre-migration backup | `backups/<cut-over-run>/` with its manifest | Kept where `--migrate` can restore it until step 3: it is the starting point of a re-migration (17.2). Then archived like every backup |
| `LEGACY` schema | Production database | Archived with a verified backup before step 2. Never dropped while KL9 is open |

**Retention period:** not set in this exercise. The data owner and compliance set it for the archived run evidence
and the `LEGACY` archive before the first rehearsal; until then nothing is deleted.
