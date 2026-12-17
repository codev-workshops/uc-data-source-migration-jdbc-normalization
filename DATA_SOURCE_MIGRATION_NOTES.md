# Data Source Migration Notes

The loan service now reads from the normalized **modern** schema. The legacy CDW tables are still loaded, but only as the source for a one-way migration that runs at startup.

## Architecture

| | Legacy (deprecated) | Modern (primary) |
|---|---|---|
| H2 database | `jdbc:h2:mem:legacydw` | `jdbc:h2:mem:modern` |
| DDL | `schema-legacy.sql` + `data-legacy.sql` | `schema-modern.sql` (copy of `data/modern-schema/modern_tables.sql`) |
| Entities | `entity.legacy.*` (`@Deprecated`) | `entity.modern.*` |
| Repositories | `repository.legacy.*` | `repository.modern.*` |
| JPA wiring | `LegacyDataSourceConfig` (`legacyEntityManagerFactory`, `legacyTransactionManager`) | `ModernDataSourceConfig` (`@Primary` `entityManagerFactory`, `transactionManager`) |
| Read by | `LegacyToModernMigrator` only | `LoanService` (all API endpoints) |

Startup sequence:
1. Both databases get their schema; the legacy one is seeded.
2. `MigrationRunner` (enabled by `app.migration.run-on-startup=true`) calls `LegacyToModernMigrator.migrate()`.
3. The run's report is logged. **Startup fails** if any row failed or the reconciliation checks found a mismatch.

## Migration (`LegacyToModernMigrator`)

- Tables are migrated in FK order: `loan_products` → `borrowers` → `loan_accounts` → `payments`.
- Conversions follow `data/mappings/column_mappings.md` and live in `LegacyValueParser`:
  - Dates: strict `MM/DD/YYYY` → `LocalDate`. Timestamps use midnight of the legacy date.
  - Amounts: commas are stripped, then the value is parsed as `BigDecimal`.
  - Codes are expanded to enums (`LoanStatus`, `PaymentType`, `PaymentStatus`, `BorrowerStatus`); the product status code becomes `is_active`.
- Foreign keys are resolved by natural key: `BORR_ID` → `borrowers.external_id`, `PROD_CD` → `loan_products.code`, `LN_ACCT_NBR` → `loan_accounts.account_number`.
- Denormalized borrower columns on `CDW_LN_ACCT` (`BORR_FST_NM`, `BORR_LST_NM`, `BORR_SSN_LST4`) are dropped; names now come from the borrower FK.

### Edge cases

| Case | Behaviour |
|---|---|
| Blank / NULL optional value | Stored as `NULL` |
| Blank required value (NOT NULL column) | Row is skipped and reported as a failure |
| Malformed date, number or unknown status/type code | Row is skipped and reported (field, value, reason) |
| Number that doesn't fit its `DECIMAL(p,s)` column (too many decimal places or digits) | Row is skipped and reported, instead of being rounded or failing the insert |
| Natural key or FK value with surrounding whitespace | Trimmed before duplicate checks and FK lookups |
| FK target missing (e.g. loan for a borrower that isn't in the migrated data) | Row is skipped and reported |
| Row already in the modern schema (same natural key) | Skipped as duplicate, so re-runs are idempotent |
| Unknown property type code | Raw code is kept (same as the legacy API) |

### Reconciliation

After migrating, each run checks:
- Row counts match per table (legacy vs modern).
- Sums match for `loan_accounts.original_amount`, `loan_accounts.current_balance` and `payments.total_amount`.

Seed data result: 5 borrowers, 5 products, 5 loan accounts and 10 payments are migrated, with no failures and no mismatches.

## Schema decisions

- **`payments.external_id` added** (`VARCHAR(20) UNIQUE NOT NULL`). The API exposes the legacy `PMT_SEQ_NBR` as `paymentId`, and the mapping doc allows keeping it ("legacy ID stored if needed"). It is also the duplicate-detection key. The column was added to both `data/modern-schema/modern_tables.sql` and `schema-modern.sql`.
- **`property_type` stores the full display label** (`Single Family Residence`, `Condominium`, `Multi-Family Residence`, `Townhouse`). This matches what the API already returns; the mapping doc's "Single Family" shorthand was not used.
- **Status columns store enum names** (`ACTIVE`, `POSTED`, `NSF`, ...). The API display labels (`Active`, `Posted`, `Non-Sufficient Funds`, ...) live on the enums.

## API contract

Endpoints, field names, date format (`MM/DD/YYYY`), display labels and list order are unchanged.

`GoldenFileApiTest` compares all 17 GET responses (`/api/loans`, `/api/borrowers`, plus each loan, borrower and payment list) against golden files in `src/test/resources/golden/`. The golden files were captured from the legacy-backed app before the migration.

### Intentional difference

| Field | Legacy JSON | Modern JSON | Why |
|---|---|---|---|
| `originalAmount` (whole-dollar amounts) | `285000` | `285000.00` | `DECIMAL(12,2)` keeps 2 decimal places; the legacy string `"285,000"` had none |

Values are numerically equal, so the golden test compares numbers by value. All other output is byte-identical: 6 of the 17 responses are fully identical, and the other 11 differ only in this field.

## Cleanup

- Legacy entities are marked `@Deprecated` and moved to `entity.legacy` / `repository.legacy`. They are kept because they are the migration source.
- Once the modern database is the system of record, delete `LegacyDataSourceConfig`, the `legacy` packages, `MigrationRunner`/`LegacyToModernMigrator` and the `app.datasource.legacy.*` properties.

## Other fixes

- `pom.xml`: `<relativeTo/>` → `<relativePath/>`. The original POM did not parse, so the project would not build.
