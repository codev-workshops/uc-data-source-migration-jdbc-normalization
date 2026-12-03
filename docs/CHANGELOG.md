# Change Log

A plain-language record of every change made on `rakhitha/main`: what changed and why.
Small fixes are described here in full. Larger modernisation work is summarised here and
links to its story or design document for the details.

Newest entries first.

---

## Notes links, document map and stakeholder summary (`feature/rakhitha/keep-migration-until-legacy-retired`)

- `docs/DATA_SOURCE_MIGRATION_NOTES.md`: new "Document map" section; every copied section links to its proposal
  section; references to files, proposal and cut-over plan sections, notes sections, ADRs and stories are links.
- New `docs/MIGRATION_NOTES_STAKEHOLDER_SUMMARY.md`: the notes in plain language for non-technical readers.
- New `DocsLinksTest`: every relative link in `README.md` and `docs/**.md` must point to an existing file and heading.

## Migration code kept through the rollback window (`feature/rakhitha/keep-migration-until-legacy-retired`)

Notes section 17 now keeps the migration code for as long as a rollback to legacy is possible, and removes it
right before legacy (steps 2 and 3). After a rollback, `MODERN` is treated as flawed: it is emptied by restoring the
cut-over pre-migration backup and migrated again through the full gate (17.2, cut-over plan L4). Checked on the jar.
Docs only.

## Seed pre-check script (`feature/rakhitha/seed-precheck-script`)

The planning pre-check (proposal 7.9) is committed as `docs/seed-precheck/analyze_seed.py` with its output. It is
planning evidence, not part of the build; it predates C15 and C16, which doesn't change its result on the seed.

## Runtime switch how-to (`feature/rakhitha/runtime-switch-howto`)

The migration notes (section 14.4) now explain how to switch between legacy and modern while the server runs: starting
the parallel run, the startup token, the admin page and the `curl` calls, reading the discrepancy logs and metrics,
the integrity checks, the audit log and rollback. Every command was run on the packaged jar. Docs only.

## S6: production removal and retention, documented only (`feature/rakhitha/s6-production-removal-doc`)

The steps for production are written down, and nothing is deleted in this exercise:
`docs/DATA_SOURCE_MIGRATION_NOTES.md` section 17 covers the migration gate before the cut-over (step 0), removing the
migration code once the cut-over is verified (step 1, backed by the S5 removal check), retiring legacy after the
rollback window (step 2), and what evidence is kept and where. Details: `docs/stories/S6-production-removal-doc.md`.

## S5: migration notes, modern default and removal check (`feature/rakhitha/s5-docs-cleanup`)

`docs/DATA_SOURCE_MIGRATION_NOTES.md` records every decision with its reasoning, the limitations, the production
blockers (KL8, KL9), the dropped columns and the data-quality baseline. The application now serves the modern schema by
default (`app.loan-service.mode=modern`; rollback is `mode=legacy`), and the legacy classes are flagged `@Deprecated`.
A removal check on a scratch branch, not merged, deleted the migration folders: the suite still passed in legacy and
modern mode after two fixes, both in this change. Migration-only tests now live in the migration folders, and
`--migrate` fails instead of silently succeeding when the migration code is missing.
Natural keys and the references to them are now stored exactly as legacy holds them (rule C16), so a padded ID
finds the same record in both modes; a restore no longer needs the Hibernate schema check to pass.
The notes now explain how to start from an empty database, what `--migrate` does, and how a new database is seeded after removal.
Details: `docs/stories/S5-docs-cleanup.md`; report: `docs/test-reports/05-final/README.md`.

## S4B: performance benchmark and the C15 API-text fix (`feature/rakhitha/s4b-performance`)

A benchmark (`./mvnw verify -Pperformance`) generates legacy-format data, migrates it with the real `--migrate`,
verifies it and only then times legacy, legacy with extra indexes and modern. Its first run found an API break the seed
data could not show: blank and padded text was trimmed or turned into `NULL`, so `email`, `employmentStatus` and other
fields changed from `""` to `null` (and a blank `propertyType` to `"Unknown"`). Text the API returns is now stored exactly
as legacy holds it (rule C15, logged as `KEPT_AS_STORED`), and a new contract test sets every nullable legacy column
to `NULL`, `''`, whitespace and padded text and compares the legacy and modern output of every endpoint.
Details: `docs/stories/S4B-performance.md`; report: `docs/test-reports/04b-performance/README.md`.

## S4: final regression (`feature/rakhitha/s4-regression-report`)

The 20 golden cases now pass in every mode on the final code: exact in `legacy` and the two legacy-returning
migration routes, and only the 15 approved ID1 scale changes in the modern-returning routes and `mode=modern`.
A new test proves every endpoint has golden cases. Per-story test-report folders are no longer committed: every
build regenerates them, and only the S0 baseline, the golden files and one final summary stay in git.
Details: `docs/stories/S4-final-regression.md`; summary: `docs/test-reports/04-final/README.md`.

## S3B: parallel run and runtime switch (`feature/rakhitha/s3b-parallel-run`)

`mode=migration` now runs the legacy and modern services side by side. Each request follows the live route
(`LEGACY_ONLY`, `BOTH_RETURN_LEGACY`, `BOTH_RETURN_MODERN`, `MODERN_ONLY`), returns that side's response unchanged,
compares both and logs any unapproved difference as a `MIGRATION_DISCREPANCY` ERROR. A local-only admin page on
127.0.0.1:8081 switches the route without a restart, shows per-route metrics and runs the migration's integrity
checks; every POST needs the page's Origin and a startup token and is audited. All 4 stages pass the 20 golden cases
with zero discrepancies. Everything new is under `com.workshop.loanservice.migration`. Details:
`docs/stories/S3B-parallel-run.md`.

---

## S3: typed modern service (`feature/rakhitha/s3-modern-service`)

- Added `service.LoanService` on the typed modern repositories and `app.loan-service.mode=modern`; startup refuses an
  empty `MODERN` schema. Details: [S3 story](stories/S3-modern-service.md).
- The migration now keeps legacy row order as `id` order, so list endpoints keep their order in `mode=modern`.
- The regression harness gains `golden.strict=approved`, allowing only ID1 and ID2 from `golden/allowed-differences.json`.
- `mode=legacy` is unchanged (20/20 identical); `mode=modern` matches 20/20 apart from 15 approved ID1 scale differences.

## S2: `--migrate` migration utility

- Added the separate `--migrate` utility under `com.workshop.loanservice.migration.utility`: verified backup and
  restore, strict parsing and code mapping, payment ID derivation, KL9 stop checks, I1-I11, DQ1, change log, report
  and a non-rotating audit log. Settings in `src/main/resources/migration/`, imported optionally.
- Seed data migrates 5/5/5/10 with zero rejections; evidence in `docs/test-reports/02-migration/`.
- `.gitignore`: `backups/`, `migration-reports/`, `logs/`.

## 2026-12-02 — S1: modern schema, entities, repositories and second data source (`feature/rakhitha/s1-modern-persistence`)

**What changed**

Added Flyway with `V1__create_modern_tables.sql` (the target DDL plus the approved `payments.payment_id`
and CHECK constraints), typed entities, enums and repositories for the `MODERN` schema, and a second
persistence unit. The application now uses one H2 file database `./data/db/loandb`: the primary data
source points at `MODERN`, the legacy data source at `LEGACY`, where the unchanged legacy scripts run
once. Details: [S1 story](stories/S1-modern-persistence.md).

**Why**

Task 1, and the target that the migration (S2) writes to and the typed service (S3) reads from.

**Impact**

No API change: `mode=legacy` still serves the original code, and all 20 golden responses are
identical. Data now survives restarts; delete `./data/db/` to reset. `MODERN` stays empty until S2.

---

## 2026-12-02 — S0B: service interface and legacy move (`feature/rakhitha/s0b-service-interface`)

**What changed**

The original `LoanService` and the `Legacy*` entities and repositories moved unchanged into
`legacy.*` (only `package` and `import` lines changed). The controllers now depend on the new
`LoanOperations` interface, served by `LegacyLoanServiceAdapter`. The new setting
`app.loan-service.mode=legacy` picks the implementation at startup; any other value stops startup.
Details: [S0B story](stories/S0B-service-interface.md).

**Why**

S3 adds the typed service and S3B the parallel run behind the same interface. `mode=legacy` must
keep running the original code as the reference and the rollback (R2).

**Impact**

No API change: all 20 golden responses are identical to the S0 baseline.

---

## 2026-12-02 — S0: record the API baseline (`feature/rakhitha/s0-api-baseline`)

**What changed**

Test code only; no production code changed. Added the API regression harness, recorded the 20
golden API responses, a legacy data baseline and a manifest of the frozen legacy files.
Added `maven-failsafe-plugin` to `pom.xml` so `./mvnw verify` runs the integration tests.
Details: [S0 story](stories/S0-api-baseline.md); evidence: [00-baseline](test-reports/00-baseline/).

**Why**

The migration must not change any API response. The "before" responses have to be captured on the
original code, before anything else changes, so every later story can be compared with them.

**Impact**

None on the application. Every build now fails if an API response, the legacy data or a frozen
legacy file differs from this baseline.

---

## 2026-12-02 — Add the approved migration plan and architecture documents (`feature/rakhitha/architecture-docs`)

**What changed**

Added `docs/architecture/` with the approved migration plan. No code changed.

1. `00_MIGRATION_PROPOSAL.md`: the full approved proposal, with every decision (ADRs, DV1–DV5, ID1–ID2, KL3–KL9, R1–R4), checks I1–I11 and DQ1, and the test strategy.
2. `01_CURRENT_ARCHITECTURE.md`: today's system as verified.
3. `02_TRANSITION_ARCHITECTURE.md`: legacy and modern side by side during the migration.
4. `03_FINAL_ARCHITECTURE.md`: the fully cleaned-up target (not reached in this exercise).
5. `04_STAKEHOLDER_BRIEF.md`: plain-language summary with disclaimers and caveats.
6. `05_IMPLEMENTATION_PLAN.md`: development stories S0–S6.
7. `06_PRODUCTION_CUTOVER_PLAN.md`: every production check, stop point and go/no-go decision.

**Why**

So that the plan, its reasoning and its caveats are reviewed and agreed before any code changes,
and so that every later story can link back to the decision it implements. KL9 records the 4 legacy
columns the mapping drops, which cannot be recreated once legacy is retired; each must be confirmed
by the data owner before a production migration.

**Impact**

Documentation only. The application, build and API are unchanged.

---

## 2026-12-02 — Fix the broken build and README (`feature/rakhitha/fix-build`)

**What changed**

1. `pom.xml`: replaced the invalid `<relativeTo/>` tag in the `<parent>` block with `<relativePath/>`.
2. Added the Maven wrapper scripts `mvnw` and `mvnw.cmd`, and regenerated
   `.mvn/wrapper/maven-wrapper.properties` with `mvn wrapper:wrapper`. Maven stays at 3.9.6.
   Added `.gitattributes` so `mvnw` is always checked out with LF line endings and
   `mvnw.cmd` with CRLF.
3. `README.md`: corrected the payment history endpoint from `GET /api/payments/loan/{loanId}`
   to `GET /api/loans/{loanId}/payments`.
4. Added this change log, `docs/CHANGELOG.md`.

**Why**

1. `relativeTo` is not a Maven POM element, so Maven rejected the file
   ("Malformed POM ... Unrecognised tag: 'relativeTo'") and nothing could be built or run.
   `<relativePath/>` is the intended tag: it tells Maven to fetch the Spring Boot parent
   from the repository instead of looking for `../pom.xml`.
2. The README's Quick Start says to run `./mvnw spring-boot:run`, but only the wrapper
   properties file was committed, not the scripts, so that command failed. With the scripts,
   the project builds without a local Maven install. Without `.gitattributes`, a Windows
   checkout with `core.autocrlf=true` gives `mvnw` CRLF line endings, and running it from
   WSL or Git Bash fails before Maven starts.
3. The README listed an endpoint that does not exist. `LoanController` serves payment history
   at `/api/loans/{loanId}/payments`.
4. To keep one plain-language record of every change and the reason for it, in `docs/`
   next to the other project documents.

**Impact**

No change to application behaviour. The project now builds, and `./mvnw test` passes
(1 test: application context loads).
