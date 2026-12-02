# Loan Service: Current Architecture (Legacy, today)

**Status:** verified against `rakhitha/main` (includes [PR #151](https://github.com/codev-workshops/uc-data-source-migration-jdbc-normalization/pull/151)).
**Purpose:** record exactly what exists before the migration. This is the baseline that every later state is compared with (S0 golden files).

---

## 1. Overview

A single Spring Boot service exposes a read-only REST API over a simulated legacy data warehouse (CDW). All data is stored as text. The service layer parses strings and expands codes on every request.

```mermaid
flowchart LR
    Client["API client"] -->|HTTP JSON| LC["LoanController<br/>/api/loans"]
    Client -->|HTTP JSON| BC["BorrowerController<br/>/api/borrowers"]
    LC --> LS["LoanService<br/>parses strings, expands codes,<br/>builds DTOs"]
    BC --> LS
    LS --> R["Legacy*Repository (4)<br/>Spring Data JPA, String IDs"]
    R --> E["Legacy* entities (4)<br/>all fields String"]
    E --> DB[("H2 in-memory 'legacydw'<br/>CDW_* tables, VARCHAR only<br/>recreated on every start")]
```

## 2. Technology

| Item | Value |
|---|---|
| Language / runtime | Java 17 |
| Framework | Spring Boot 3.2.3 (Web, Data JPA / Hibernate) |
| Database | H2, in-memory `jdbc:h2:mem:legacydw` |
| Schema / data setup | `spring.sql.init.*` runs `schema-legacy.sql` and `data-legacy.sql` at every start |
| Build | Maven wrapper 3.9.6 |
| Tests | One `contextLoads` test |
| Not present | Flyway, Lombok, Actuator, Spring Security, crypto libraries |

## 3. Code structure

```
com.workshop.loanservice
├── LoanServiceApplication.java
├── controller/   LoanController, BorrowerController
├── service/      LoanService          all parsing and code expansion
├── dto/          LoanSummaryDto, BorrowerDto, PaymentDto
├── entity/       LegacyBorrower, LegacyLoanProduct, LegacyLoanAccount, LegacyPayment
└── repository/   Legacy*Repository (4)
src/main/resources: application.properties, schema-legacy.sql, data-legacy.sql
```

## 4. Data model (legacy CDW)

| Table | Key | Characteristics |
|---|---|---|
| `CDW_BORR_MSTR` | `BORR_ID` (VARCHAR) | Borrower master. Dates `MM/DD/YYYY` text, income with commas, credit score as text, `BORR_SSN_ENCR` (format unknown) |
| `CDW_LN_PROD` | `PROD_CD` (VARCHAR) | Products. Term and rates as text; type codes `FXD`, `ARM`, `FHA`, `VA`, "etc." |
| `CDW_LN_ACCT` | `LN_ACCT_NBR` (VARCHAR) | Loans. **Denormalized:** copies borrower name and SSN last 4. Amounts as text with commas; codes `ACT/CLO/DFT/FRB`, `SFR/CND/MFR/TWN` |
| `CDW_PMT_HIST` | `PMT_SEQ_NBR` (VARCHAR, e.g. `PMT-2025120001`) | Payments. Dates as text; codes `REG/EXT/PRT/PRE`, `PST/REV/NSF/PND` |

- No foreign keys, no CHECK constraints, no typed columns.
- Seed data: 5 borrowers, 5 products, 5 loans, 10 payments.

```mermaid
erDiagram
    CDW_BORR_MSTR ||..o{ CDW_LN_ACCT : "BORR_ID (not enforced)"
    CDW_LN_PROD ||..o{ CDW_LN_ACCT : "PROD_CD (not enforced)"
    CDW_LN_ACCT ||..o{ CDW_PMT_HIST : "LN_ACCT_NBR (not enforced)"
```

## 5. API contract (must not change)

| Endpoint | Behaviour today |
|---|---|
| `GET /api/loans` | 200, 5 loans, in table scan order |
| `GET /api/loans/{id}` | 200; **500** for an unknown ID (default Spring error body) |
| `GET /api/loans/{loanId}/payments` | 200, sorted by payment date **as text**, descending; unknown loan gives `[]` |
| `GET /api/borrowers` | 200, 5 borrowers, `"loans": null` |
| `GET /api/borrowers/{id}` | 200 with `loans[]`; **500** for an unknown ID |

Payload rules: dates `MM/dd/yyyy`; codes shown as labels ("Active", "Single Family Residence"); a `null` code shows "Unknown"; unknown codes pass through; amounts keep the scale of the source text (`285000`).

## 6. Request flow

1. The controller calls `LoanService`.
2. `LoanService` loads `Legacy*` entities (all `String`).
3. It removes commas and parses amounts, parses dates, expands codes, joins the copied borrower name.
4. It builds the DTO; Jackson writes JSON.
5. Errors: `RuntimeException` becomes HTTP 500 through Spring Boot's default handler.

## 7. Known weaknesses (reasons to migrate)

| Weakness | Effect |
|---|---|
| Everything is text | Parsing on every request; bad values only fail at read time |
| Text date sort | Payments across years sort wrongly (`12/15/2024` before `01/15/2025`) |
| No foreign keys | Orphan loans or payments are possible |
| Denormalized borrower copies | Names in loans can drift from the borrower master |
| In-memory database | Data is recreated from SQL on every start; no recovery point |
| No backups, no tests beyond startup | No safety net for change |
| Unknown SSN encryption | No algorithm, key or decryption information anywhere (KL8) |
| Columns the mapping drops | `BORR_REC_TYP`, copied borrower names, `BORR_SSN_LST4` cannot be recreated once legacy is retired (KL9) |
| HTTP 500 for unknown IDs | Not ideal, but clients may rely on it (KL3) |

## 8. Observed data-quality findings in the seed data

These exist today and are carried forward unchanged (DQ baseline):
- `PMT-2025120001`, `PMT-2025110001`: principal + interest + escrow (1,887.02) ≠ total (1,487.02).
- `PMT-2025110003`: late fee 47.50 not in the total.
- `PMT-2025120003`, `PMT-2025110003`: received after the payment date.
- `LN-2018-00089`: 15 delinquency days while active.
- Every `BORR_SSN_LST4` equals the borrower's phone suffix.
