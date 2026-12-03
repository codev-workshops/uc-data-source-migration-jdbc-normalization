# Loan Service Data Migration: Results for Stakeholders

*For non-technical readers. A plain-language summary of the [migration notes](DATA_SOURCE_MIGRATION_NOTES.md): what
was done, what it proved, what is still open and how production would go. The plan as written before the work is in
the [stakeholder brief](architecture/04_STAKEHOLDER_BRIEF.md). Each section links to the full detail.*

---

## 1. In one sentence

The loan service now reads its data from a modern, well-structured store, and **every answer it gives is the same as
before**, apart from two small approved corrections.

## 2. What was delivered

| What | In plain words | Detail |
|---|---|---|
| New data store | Dates, amounts and statuses are stored with their real type, and records are linked so they cannot point to things that don't exist | [Notes section 1](DATA_SOURCE_MIGRATION_NOTES.md#1-summary) |
| Migration tool | Copies the old data into the new store. It takes a checked backup first, checks the result in 12 ways and logs every change. If any check fails, it undoes everything | [Notes section 14.2](DATA_SOURCE_MIGRATION_NOTES.md#142-what---migrate-does) |
| New service | Answers every request from the new store | [Notes section 1](DATA_SOURCE_MIGRATION_NOTES.md#1-summary) |
| Side-by-side mode | Old and new answer the same request and are compared automatically; an operator can switch between them without a restart | [Notes section 14.4](DATA_SOURCE_MIGRATION_NOTES.md#144-switching-the-data-source-at-runtime-parallel-run) |
| Proof | Every answer the old service gave was recorded before the work started, and every build compares the new service with it | [Final regression report](test-reports/04-final/README.md) |
| Documentation | Every decision with its reasons, the alternatives and the limitations | [Migration notes](DATA_SOURCE_MIGRATION_NOTES.md) |

**Result on the sample data:** all records were copied, none was rejected, every check passed, and the only
differences in the answers are the approved ones below.

## 3. What users of the service will notice

| | Changes? |
|---|---|
| Field names, structure, error codes, ordering of lists | **No** |
| Amounts | Always shown with their decimal places (`285000.00` instead of `285000`). The value is the same |
| Payment history | Sorted by the real date, which fixes wrong ordering when payments span several years |
| Empty or space-padded text and IDs | **No**: kept exactly as stored, so answers don't change. A test checks every optional field this way |

Detail: [notes section 7](DATA_SOURCE_MIGRATION_NOTES.md#7-intentional-differences-id1-id2-copied).

## 4. How it is kept safe

- **The old data is never changed.** The migration only reads it.
- **Backups** are taken and checked before every migration run.
- **Automatic undo:** any failed check undoes the whole run.
- **No guessing:** a value that can't be read is rejected and reported, never invented. Active loans and their
  payments may never be rejected ([notes section 12](DATA_SOURCE_MIGRATION_NOTES.md#12-rejection-policy-r4)).
- **No new data problems:** problems already in the old data are copied unchanged and listed, and a check proves the
  migration adds none ([notes section 11](DATA_SOURCE_MIGRATION_NOTES.md#11-data-quality-baseline-dq1)).
- **One step back:** a single setting returns the service to the old system.

## 5. Problems found in the existing data

These are in the old data today. The migration does not fix financial data; it records each problem for the business
to review. Detail: [notes section 11](DATA_SOURCE_MIGRATION_NOTES.md#11-data-quality-baseline-dq1).

| Problem | Example on the sample data |
|---|---|
| Payment parts don't add up to the total | Two payments are 400.00 apart |
| A late fee isn't included in the total | One payment (47.50) |
| A payment received after its due date | Two payments (plausible, recorded for review) |
| Days overdue on a loan marked active | One loan (plausible, recorded for review) |
| The SSN last 4 digits always equal the phone's last 4 | Every loan (suggests the sample data is synthetic) |

## 6. What must be decided before production

| # | Decision | Who | Why it matters | Detail |
|---|---|---|---|---|
| 1 | **How the customer SSN is encrypted** | Security key owners | Nothing in the project says how, so it is copied as it is. It must be confirmed or re-encrypted before production | [Notes section 9](DATA_SOURCE_MIGRATION_NOTES.md#9-production-blockers) |
| 2 | **Four old fields are not carried over** (a record type, copied first and last names, copied SSN last 4 digits) | Data owner | Once the old system is retired they are **gone for good**. Each drop must be confirmed in writing, or kept | [Notes section 10](DATA_SOURCE_MIGRATION_NOTES.md#10-dropped-data-kl9) |
| 3 | Which non-active records may be rejected, if any | Data owner, approver | Only duplicates, incomplete inactive records or obsolete records, each with an approver | [Notes section 12](DATA_SOURCE_MIGRATION_NOTES.md#12-rejection-policy-r4) |
| 4 | How long reports, backups and logs are kept | Data owner, compliance | They contain production data | [Notes section 17.5](DATA_SOURCE_MIGRATION_NOTES.md#175-retention) |
| 5 | How long the rollback window stays open | Approver | Until it closes, the migration tool and the old system must both stay | [Notes section 17.2](DATA_SOURCE_MIGRATION_NOTES.md#172-step-1-the-rollback-window-and-re-migration) |

Decisions 1 and 2 are **production blockers**: no production rehearsal starts while they are open.

## 7. How production would go

Detail: [notes section 17](DATA_SOURCE_MIGRATION_NOTES.md#17-production-removal-and-retention) and the
[production cut-over plan](architecture/06_PRODUCTION_CUTOVER_PLAN.md).

1. **Close the blockers** (section 6 above).
2. **Rehearse** on a copy of production data until a run is flawless: no unexplained rejection, every check passing.
3. **Migrate production.** It must be flawless too, or it is undone and there is no go-live.
4. **Run old and new side by side** on real traffic. Any unapproved difference stops the switch.
5. **Switch to the new store.** The old system and the migration tool stay available (the rollback window).
6. **If anything goes wrong, go back to the old system.** The new data is then treated as flawed: the cause is fixed,
   the new store is emptied, and the migration is run again from the old data, which may have changed in the
   meantime. All the checks and the side-by-side run are repeated before switching again.
7. **Once the rollback window is closed,** remove the migration tool, then archive and retire the old system.

**Nothing has been removed in this exercise.** The migration tool, the old system, the reports and the backups are
all still in place.

## 8. Performance

Measured on a small test setup, so the numbers compare the options with each other, not with production. Detail:
[performance report](test-reports/04b-performance/README.md).

- **Searching payments by date is about 11 times faster** in the new store, because dates are stored as real dates.
- **Reading one loan or the full loan list is slightly slower** (under a millisecond per loan, about 4 ms for 2,000
  loans), because the new store looks up the borrower and product separately instead of keeping copies. Nobody would
  notice this, and it can be tuned.
- **The new store takes less space:** about 15% less for payments and 31% less for loans.
- **Migration speed:** about 770 records per second on the test setup. A rehearsal on a production copy gives the real
  figure for planning the cut-over.

## 9. Caveats

| # | Caveat | What it means |
|---|---|---|
| 1 | Only sample data was used (5 customers, 5 loans, 10 payments, plus generated test data for performance) | A clean result proves the method, not the outcome on real data. Production data must be rehearsed |
| 2 | Some known imperfections of the old service are kept on purpose (for example an error code for unknown records) | Changing them could break existing users. They are listed as future improvements ([notes section 8](DATA_SOURCE_MIGRATION_NOTES.md#8-known-limitations-kl3-to-kl9-copied)) |
| 3 | Status lists may be incomplete for real data | Unknown values are caught and reported, never silently stored |

## 10. Where to read more

The [document map](DATA_SOURCE_MIGRATION_NOTES.md#document-map) in the notes lists every document and report.
