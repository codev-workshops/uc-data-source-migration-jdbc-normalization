# S1: modern schema, entities, repositories and second data source (Task 1)

**Branch:** `feature/rakhitha/s1-modern-persistence` · **Plan:** `docs/architecture/05_IMPLEMENTATION_PLAN.md` · **Evidence:** `docs/test-reports/01-modern-persistence/`

*As a* developer, *I want* the typed modern schema, entities and repositories next to the untouched legacy ones, *so that* the migration (S2) and the typed service (S3) have somewhere to write and read.

## What changed

| Item | Change |
|---|---|
| `pom.xml` | `flyway-core` (version from the Spring Boot 3.2.3 parent) |
| `db/migration/V1__create_modern_tables.sql` | `modern_tables.sql` plus DV1 (`payments.payment_id VARCHAR(20) UNIQUE NOT NULL`) and DV5 (5 named CHECK constraints). `data/modern-schema/modern_tables.sql` updated to match |
| `application.properties` | One H2 file database `./data/db/loandb`: `spring.datasource.*` → `MODERN`, `app.datasource.legacy.*` → `LEGACY`; `spring.sql.init.mode=never`; Flyway on `MODERN` only, `clean-disabled=true` |
| `config.DataSourceConfig` | `@Primary` data source, `entityManagerFactory` (`entity`, `hibernate.default_schema=MODERN`) and `transactionManager`. Hibernate `ddl-auto` is `none` in `mode=legacy` and `validate` otherwise; `app.datasource.modern.ddl-auto` overrides it |
| `legacy.config.LegacyDataSourceConfig` | `legacyDataSource`, `legacyEntityManagerFactory` (`legacy.entity`, `LEGACY`, `ddl-auto=none`), `legacyTransactionManager` |
| `legacy.config.LegacySeedInitializer` | Runs the unchanged `schema-legacy.sql` and `data-legacy.sql` only while `LEGACY` has no tables, so the file database is seeded once and survives restarts |
| `entity.*` | `Borrower`, `LoanProduct`, `LoanAccount`, `Payment` (`LocalDate`, `LocalDateTime`, `BigDecimal` with the DDL precision, `Integer`, `Boolean`); enums `BorrowerStatus`, `LoanStatus`, `PaymentType`, `PaymentStatus`; `@ManyToOne(LAZY, optional = false)` plus inverse `@OneToMany`; equality on the natural key |
| `repository.*` | `findByExternalId`, `findByCode`, `findByAccountNumber`, `findByBorrowerExternalId`, `findByPaymentId`; loan finders load borrower and product with `@EntityGraph`; payments by loan ordered `payment_date DESC, payment_id DESC` (ID2) |
| Tests | `IsolatedDatabaseTest` gives both data sources one generated in-memory database per context |

## Tests

| Test | Proves |
|---|---|
| `SchemaConformanceTest` | V1 equals `modern_tables.sql`; V1 minus exactly the 6 approved fragments equals the original spec on `main`; migration files match `golden/flyway-migrations.sha256`; Flyway applied only V1; 4 tables, 3 FKs, 5 CHECKs, 6 indexes; `LEGACY` holds only the 4 CDW tables |
| `CheckConstraintTest` | Every enum value is accepted, a legacy code is rejected, open-ended columns take any value |
| `ModernPersistenceTest` | Hibernate `validate` passes; values come back typed with the column scale (`285000` → `285000.00`); related rows loaded in the same query; payments newest first by real date across a year boundary; natural-key equality and uniqueness |
| `LegacyPathWiringTest` (extended) | Legacy repositories use the legacy unit on `LEGACY` (5 borrowers), modern ones the primary unit on `MODERN` (empty); the seed never runs twice; open-in-view uses the primary unit |
| `DataSourceConfigTest` | `mode=legacy` never validates `MODERN`; the explicit setting wins |
| `ApiRegressionIT`, `LegacyDataBaselineIT` | 20/20 `IDENTICAL` in `exact` mode (two runs); legacy data equals the S0 manifest |

## Acceptance

| Criterion | Result |
|---|---|
| Schema equals the spec plus approved deviations only | `SchemaConformanceTest` |
| Hibernate `validate` passes | `ModernPersistenceTest.hibernateValidatesTheFlywaySchema` |
| Legacy still serves, regression `exact` | 20/20 `IDENTICAL`, two runs |
| App runs on the file database | Fresh start: Flyway applied V1, the legacy seed ran, API served. Restart: "Schema MODERN is up to date", no re-seed, API served |

## Notes

- `LegacyDataBaselineIT` now reads through `legacyDataSource`; its S0 record mode exports schema `LEGACY` (the S0 snapshot was taken from `PUBLIC`, the only schema then).
- Payment `id` uses `IDENTITY`; S2 inserts the derived IDs (DV2) and restarts the identity above the highest one (I9).
