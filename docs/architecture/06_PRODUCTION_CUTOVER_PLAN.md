# Loan Service Migration: Production Cut-over Plan

**Status:** documented only; **not executed in this exercise.**
**Principle:** every step has a check; every check is a stop point. If a check fails: **stop, roll back to the last safe state, and do not go live.**


> **Not done in this exercise:** no clean-up is performed. The `migration` package, the `legacy` code, the `LEGACY` schema, reports, logs and backups all stay in the repository. The exercise ends in the transition state with `app.loan-service.mode=modern` set. The final state is the documented target, reached only through the production cut-over plan (`06_PRODUCTION_CUTOVER_PLAN.md`, phase 6).

---

## 1. Go/no-go overview

```mermaid
flowchart TD
    P["Phase 0: Prerequisites"] -->|all closed| R["Phase 1: Rehearsals on production copy"]
    R -->|flawless run| V["Phase 2: Pre-production validation"]
    V -->|all pass| G1{"GO / NO-GO 1<br/>approve cut-over"}
    G1 -->|go| C["Phase 3: Cut-over migration"]
    C -->|flawless| PR["Phase 4: Parallel run in production"]
    PR -->|zero discrepancies| G2{"GO / NO-GO 2<br/>switch to modern"}
    G2 -->|go| M["Phase 5: mode=modern + hypercare"]
    M -->|stable, rollback window closed| X["Phase 6: Remove migration code, then legacy code; archive evidence"]
    M -->|rollback to legacy| RM["mode=legacy, fix, restore empty MODERN"] --> R
    R -->|any error| F1["Fix mapping or data, record decision, repeat"] --> R
    C -->|any error| RB["Restore from backup, stay on legacy"]
    PR -->|any discrepancy| RL["Route back to LEGACY_ONLY, investigate"]
    M -->|regression| L3["mode=legacy restart"]
```

## 2. Roles

| Role | Responsibility |
|---|---|
| Migration lead | Runs the utility, owns the checklist |
| Data owner (business) | Approves rejections, data-quality findings and change-log review |
| Security / key owner | Closes KL8 (SSN encryption) |
| Operations / DBA | Backups, restore, environment, monitoring |
| Approver | Signs each go/no-go |

## 3. Phase 0: Prerequisites (stop if any is open)

| # | Check | Pass condition |
|---|---|---|
| 0.1 | **KL8 SSN encryption** | Key owners confirm format; decision on keyed hash or managed encryption recorded; production blocker closed |
| 0.1b | **KL9 dropped data** | Data owner confirms in writing that dropping `BORR_REC_TYP`, the copied borrower names and `BORR_SSN_LST4` is intended; any mistaken drop is fixed (Flyway `V2` + mapping) before rehearsal |
| 0.2 | Code-list completeness (DV5) | Production distinct values profiled; every code known, or added via enum + mapper + Flyway `V2` |
| 0.3 | Retention purge (suggested) | Expired data purged in the legacy system under its own approved process, with a backup first |
| 0.4 | Release build | The release commit passes the full suite, `CleanMigrationGateIT`, `DiscrepancyGateIT`, `MigrationNotesCompletenessTest` |
| 0.5 | Flyway | Production `MODERN` at expected version; `clean` disabled |
| 0.6 | Backup storage | Location, capacity and access confirmed; restore rehearsed |
| 0.7 | Cut-over window | Agreed, sized from the rehearsal timings |
| 0.8 | Rollback owners | Named and available during the window |

## 4. Phase 1: Rehearsals on a production copy (repeat until flawless)

Run `java -jar loan-service.jar --migrate` on a masked copy of production in a non-production environment.

| # | Check | Pass condition |
|---|---|---|
| 1.1 | Pre-flight backup | Backup and manifest written and verified; otherwise exit 1 |
| 1.2 | Exit code | 0 |
| 1.3 | I1 Row counts | Legacy − approved rejections = modern, per table |
| 1.4 | I2 Amount totals | Equal after conversion |
| 1.5 | I3 Status/type counts | Each legacy code count equals its mapped value count |
| 1.6 | I4 References | No loan without borrower/product; no payment without loan |
| 1.7 | I5 Required fields | None empty |
| 1.8 | I6 Field-by-field | Every mapped value equal |
| 1.9 | I7 Rejections | Zero unexplained; every rejection non-operational with an approved category (`DUPLICATE`, `INCOMPLETE_INACTIVE`, `OBSOLETE`) |
| 1.10 | Operational records | **No** rejected `ACT`/`DFT`/`FRB` loan, or its borrower, product or payments |
| 1.11 | I8 Legacy unchanged | Counts, totals, schema hash equal the pre-run manifest |
| 1.12 | I9 Identity | Next IDs above highest migrated ID |
| 1.13 | I10 Payment IDs | `payment_id` = `PMT_SEQ_NBR`; every `id` derived or logged `ID_GENERATED` |
| 1.14 | I11 Foreign keys | Every FK points to the correct parent |
| 1.14b | KL9 stop checks | Every `BORR_REC_TYP` is `PRI`; every copied loan borrower name equals the borrower master; otherwise the run fails |
| 1.15 | DQ1 Data quality | Findings identical before and after; none introduced; all reviewed by the data owner |
| 1.16 | Change log | Every line reviewed and accepted; SSN, email, phone masked |
| 1.17 | Restore test | `--migrate --app.backup.restore-from=<run>` restores `MODERN` exactly |
| 1.18 | Timing | Migration + backup + restore fit the cut-over window |

**On any failure:** fix the mapping or the data at source, or record an approved decision; rerun from a fresh copy. Archive every rehearsal's evidence.

## 5. Phase 2: Pre-production validation (on the flawless rehearsal)

| # | Check | Pass condition |
|---|---|---|
| 2.1 | API regression | Golden replay: `exact` in `mode=legacy`; ID1/ID2-only in `migration`/`modern` |
| 2.2 | Parallel run (R3) | `BOTH_RETURN_LEGACY` then `BOTH_RETURN_MODERN` on production-like traffic: **zero `MIGRATION_DISCREPANCY`** |
| 2.3 | Load test | Peak concurrency, legacy vs modern, within agreed limits |
| 2.4 | Soak test | Several hours in `mode=migration` (dual reads) without errors or resource growth |
| 2.5 | Query plans | Indexes used on the production database engine |
| 2.6 | Rollback drill | `mode=legacy` restart returns exact baseline responses |

### GO / NO-GO 1 (approve cut-over)
All of Phases 0 to 2 pass, evidence archived, approver signs.

## 6. Phase 3: Cut-over migration (production)

| # | Step / check | Stop if |
|---|---|---|
| 3.1 | Freeze writes to the legacy source (if the source is live) | Freeze not confirmed |
| 3.2 | Service in `mode=legacy` | Not confirmed |
| 3.3 | Run `--migrate` (backup first) | Backup fails (exit 1) |
| 3.4 | Same checks as 1.2 to 1.16 | **Any** failure → restore (L2), stay on legacy, no go-live |
| 3.5 | Change log matches the last rehearsal, or new lines reviewed | Unreviewed lines |
| 3.6 | Archive report, change log, audit log, manifest | Archive incomplete |

## 7. Phase 4: Parallel run in production

How to start the parallel run, get the admin token and switch routes: `docs/DATA_SOURCE_MIGRATION_NOTES.md`, section 14.4.

| Stage | Route | Stop condition → action |
|---|---|---|
| 4.1 | `mode=migration`, `LEGACY_ONLY` | Any regression → `mode=legacy` |
| 4.2 | `BOTH_RETURN_LEGACY` | Any `MIGRATION_DISCREPANCY` → back to `LEGACY_ONLY`, investigate |
| 4.3 | Admin integrity run (I1–I11, DQ1) | Any failure → `LEGACY_ONLY`, investigate |
| 4.4 | `BOTH_RETURN_MODERN` | Any discrepancy or error → `BOTH_RETURN_LEGACY` / `LEGACY_ONLY` |
| 4.5 | `MODERN_ONLY` | Any regression → `BOTH_RETURN_LEGACY` |

### GO / NO-GO 2 (switch to modern)
Zero discrepancies across the agreed observation period, metrics within limits, approver signs.

## 8. Phase 5: `mode=modern` and hypercare

| # | Check | Stop condition → action |
|---|---|---|
| 5.1 | Restart with `mode=modern` | Startup check fails → `mode=legacy` |
| 5.2 | Smoke test all 5 endpoints | Any difference beyond ID1/ID2 → `mode=legacy` (L3) |
| 5.3 | Monitoring for the hypercare period | Errors or latency beyond limits → `mode=legacy` |

## 9. Phase 6: Close-out

The detailed steps, checks and retention rules are in `docs/DATA_SOURCE_MIGRATION_NOTES.md`, section 17.

| # | Step |
|---|---|
| 6.1 | When the rollback window ends (approver signs), not before: delete the `migration` folders in one step (package, resources, tests), after archiving `reconciliation.sql` to `docs/`; suite and regression pass in `mode=modern`; port 8081 no longer opens |
| 6.2 | Archive and retain: `docs/test-reports/**`, golden files, backups with manifests, migration reports, `logs/migration-audit.log`, the parallel-run logs, every rehearsal's evidence (notes section 17.4) |
| 6.3 | Right after 6.1: archive the `LEGACY` schema with a verified backup, then remove `legacy.*`, `schema-legacy.sql`, `data-legacy.sql`, the legacy data source, `LoanServiceSelectionConfig` and `app.loan-service.mode`; drop `LEGACY`. Suite and modern regression pass. This reaches the final architecture |

## 10. Rollback summary

| Level | Trigger | Action | Result |
|---|---|---|---|
| L1 | Error or check failure during `--migrate` | Automatic transaction rollback | `MODERN` unchanged |
| L2 | Problem found after a committed run | `--migrate --app.backup.restore-from=<run>` | `MODERN` restored from verified backup |
| Route | Discrepancy during parallel run | Admin route back to `LEGACY_ONLY` | Legacy answers, no restart |
| L3 | Regression after switching | `mode=legacy` restart; tagged redeploy as fallback | Original code serves |
| L4 | Going forward again after L3 (rollback window still open) | `MODERN` is treated as flawed: fix, restore the cut-over pre-migration backup (empty `MODERN`), repeat from phase 1 (notes section 17.2) | `MODERN` rebuilt from current legacy data |

## 11. Never do

- Go live with an open production blocker (KL8, KL9) or an unexplained rejection.
- Drop or archive-delete the `LEGACY` schema before KL9 is closed and a verified archive exists.
- Go live with any rejected operational record or any `MIGRATION_DISCREPANCY`.
- Edit an applied Flyway version or run `flyway clean`.
- Change or correct legacy data from the migration utility.
- Delete reports, logs, backups or change logs.
- Remove the migration code while a rollback to legacy is still possible.
