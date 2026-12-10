# Data Source Migration Notes: Legacy CDW → Modern Schema

## Summary

The loan service now reads from the normalized modern schema (`borrowers`, `loan_products`,
`loan_accounts`, `payments`). The legacy `CDW_*` tables are still loaded at startup, but only
`DataMigrationService` reads them, to populate the modern tables. The REST API contract is unchanged.

```
CDW_BORR_MSTR ─┐
CDW_LN_PROD  ──┼─► DataMigrationService ─► borrowers / loan_products / loan_accounts / payments ─► LoanService ─► REST API
CDW_LN_ACCT  ──┤        (JdbcTemplate read,          (JPA entities + Spring Data repositories)
CDW_PMT_HIST ──┘         JPA write, validated)
```

## Components

| Component | Location | Purpose |
|-----------|----------|---------|
| Modern entities | `entity/Borrower`, `LoanProduct`, `LoanAccount`, `Payment` | Typed fields (`Long`, `LocalDate`, `LocalDateTime`, `BigDecimal`, `Integer`, `Boolean`) and `@ManyToOne` / `@OneToMany` relationships |
| Modern repositories | `repository/BorrowerRepository`, `LoanProductRepository`, `LoanAccountRepository`, `PaymentRepository` | Lookups by business key (`external_id`, `code`, `account_number`); `@EntityGraph` avoids N+1 loads |
| Modern DDL | `src/main/resources/schema-modern.sql` | Runtime copy of `data/modern-schema/modern_tables.sql` |
| `LegacyValueParser` | `migration/` | Date, amount, integer and code conversions from `data/mappings/column_mappings.md` |
| `DataMigrationService` | `migration/` | Reads `CDW_*` rows with `JdbcTemplate`, transforms them and saves them through the modern repositories in one transaction |
| `MigrationValidator` | `migration/` | Compares legacy and modern data: row counts, amount totals and FK links |
| `DataMigrationRunner` | `migration/` | Runs migration and validation at startup, before the web server accepts requests |
| `LoanService` | `service/` | Now reads modern repositories only; no string parsing left |

## Migration order and FK resolution

1. **borrowers**: `BORR_ID` → `external_id`
2. **loan_products**: `PROD_CD` → `code`
3. **loan_accounts**: `BORR_ID` → `borrowers.id` (looked up by `external_id`), `PROD_CD` → `loan_products.id` (looked up by `code`). The denormalized `BORR_FST_NM`, `BORR_LST_NM` and `BORR_SSN_LST4` columns are dropped; borrower name now comes from the `borrower` relationship.
4. **payments**: `LN_ACCT_NBR` → `loan_accounts.id` (looked up by `account_number`)

## Transformations

| Pattern | Rule | Example |
|---------|------|---------|
| Dates | Strict `MM/dd/uuuu` → `LocalDate`; `*_CRET_DT` / `*_UPDT_DT` → `LocalDateTime` at start of day | `02/15/2019` → `2019-02-15` |
| Amounts | Strip commas → `BigDecimal` | `1,487.02` → `1487.02` |
| Integers | Credit score, term, delinquency days → `Integer` | `"745"` → `745` |
| Borrower status | `ACT`→`ACTIVE`, `INA`→`INACTIVE` | |
| Product status | `ACT`→`true`, `INA`→`false` (`is_active`) | |
| Loan status | `ACT`→`ACTIVE`, `CLO`→`CLOSED`, `DFT`→`DEFAULT`, `FRB`→`FORBEARANCE` | |
| Property type | `SFR`→`Single Family Residence`, `CND`→`Condominium`, `MFR`→`Multi-Family Residence`, `TWN`→`Townhouse` | |
| Payment type | `REG`→`REGULAR`, `EXT`→`EXTRA`, `PRT`→`PARTIAL`, `PRE`→`PREPAYMENT` | |
| Payment status | `PST`→`POSTED`, `REV`→`REVERSED`, `NSF`→`NSF`, `PND`→`PENDING` | |
| Dropped | `BORR_REC_TYP`, the denormalized borrower columns on `CDW_LN_ACCT` | |

## Edge cases

- **Nulls / blanks**: blank strings become `NULL`. Columns that are `NOT NULL` in the modern schema
  (names, product fields, loan amounts and dates, payment date, amount, type, status) are checked
  before insert, so a missing value fails only that row, with a clear message.
- **Malformed data**: unparseable dates or numbers and unknown status codes fail only the affected
  row. The error is logged and added to the `MigrationReport`; the rest of the migration continues.
- **Unresolvable FKs**: a loan account whose borrower or product, or a payment whose loan account,
  was not migrated is reported and skipped.
- **Duplicates / re-runs**: rows whose business key (`external_id`, `code`, `account_number`,
  payment `external_id`) already exists are skipped, so the migration can be re-run safely.
- **Fail-fast**: with `migration.fail-on-validation-error=true` (the default), startup aborts if any row
  failed or the validator finds a mismatch.

## Validation

At startup, and in `DataMigrationServiceTest`:

| Table | Legacy rows | Modern rows |
|-------|-------------|-------------|
| borrowers | 5 | 5 |
| loan_products | 5 | 5 |
| loan_accounts | 5 | 5 |
| payments | 10 | 10 |

`MigrationValidator` also checks that legacy and modern totals match for annual income, original
amount, current balance, monthly payment and the payment amount columns, and that every loan account
and payment links to the same parent it had in the legacy data.

## API compatibility (golden files)

`src/test/resources/golden/*.json` were captured from the **legacy** implementation before the switch.
`GoldenApiComparisonTest` calls each endpoint against the modern schema and compares the JSON,
treating numbers as equal when their values are equal.

| Endpoint | Result |
|----------|--------|
| `GET /api/loans`, `GET /api/loans/{id}` | Same values; see the number-scale difference below |
| `GET /api/borrowers` | Byte-identical |
| `GET /api/borrowers/{id}` | Same values; same number-scale difference in the nested loans |
| `GET /api/loans/{loanId}/payments` | Byte-identical for all 5 loans |
| `GET /api/payments/loan/{loanId}` | Byte-identical to the route above |

### Intentional differences

1. **Number scale**: the legacy API copied the scale of the source string, so `"285,000"` was returned as
   `285000`. The modern columns are `DECIMAL(12,2)`, so the value is returned as `285000.00`. The value
   is the same; only the JSON text differs (`originalAmount` in loan summaries).
2. **`GET /api/payments/loan/{loanId}`**: this route was listed in the README, but the legacy app only
   served `GET /api/loans/{loanId}/payments` (the README route returned 404). It is now served by
   `PaymentController`, which returns the same response. The existing route is unchanged.

## Schema decisions

- **`payments.external_id`** (`VARCHAR(20) UNIQUE NOT NULL`) was added to the modern schema to keep the
  legacy `PMT_SEQ_NBR`. The API returns it as `paymentId`, so payment IDs do not change, and it is
  the duplicate-detection key for re-runs. `data/modern-schema/modern_tables.sql` and
  `data/mappings/column_mappings.md` were updated.
- **Property type** stores the full labels the legacy API already returned (`Single Family Residence`
  rather than the shorter `Single Family` mentioned in the mapping doc), so responses do not change.
- **Status values** are stored as upper-case values (`ACTIVE`, `POSTED`…). `LoanService` maps them
  to the existing API labels (`Active`, `Posted`, `Non-Sufficient Funds`…).
- **API dates** keep the legacy `MM/DD/YYYY` string format; `LoanService` formats them from `LocalDate`.

## Configuration (`application.properties`)

- A single H2 database (`jdbc:h2:mem:loandb`) holds both the legacy source and the modern target
  during the transition. `schema-legacy.sql` and `schema-modern.sql` are both run at startup.
- `spring.jpa.hibernate.ddl-auto=validate`: Hibernate checks that the entities match the SQL schema.
- `spring.jpa.open-in-view=false`: `LoanService` is `@Transactional(readOnly = true)`, and the
  repositories fetch the relationships the DTOs need.
- `migration.run-on-startup` (default `true`) and `migration.fail-on-validation-error` (default `true`).

## Legacy code

`LegacyBorrower`, `LegacyLoanProduct`, `LegacyLoanAccount`, `LegacyPayment` and their repositories are
marked `@Deprecated`. The application no longer uses them. They are kept as documentation of the CDW
mapping and can be deleted once the CDW source is retired. At that point, also remove
`schema-legacy.sql` / `data-legacy.sql` from `spring.sql.init.*` and disable `migration.run-on-startup`.

## Build fix

`pom.xml` had `<relativeTo/>` in the parent block, and Maven rejected the POM. It is now `<relativePath/>`.

## Running

```bash
mvn spring-boot:run     # migrates on startup, then serves on :8080
mvn test                # parser, migration and golden-file API tests
```
