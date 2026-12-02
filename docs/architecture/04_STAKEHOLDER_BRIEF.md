# Loan Service Data Migration: Stakeholder Brief

*For non-technical readers. What we are doing, how, how we keep it safe, and what we cannot promise.*

---

## 1. In one sentence

We are moving the loan service's data from an old storage format to a modern, well-structured one, **without changing anything the users of the service see**.

## 2. Why

Today every piece of data (dates, amounts, statuses) is stored as plain text. The system has to re-interpret it on every request. This:
- makes errors possible that only show up when someone reads the data;
- sorts payment history wrongly when it spans years;
- allows records to point to things that do not exist;
- keeps duplicated customer details that can drift apart;
- offers no backups or safety net for changes.

The modern format stores each value with its proper type and enforces the links between records.

## 3. What changes and what does not

| | Changes? |
|---|---|
| How data is stored behind the scenes | **Yes** |
| What the service returns to its users | **No**, apart from two small, approved corrections below |
| The old data | **No**: it is only read, never changed |
| Ability to go back | **Kept**: one setting switches back to the original system |

**The two approved corrections:**
1. Amounts always show two decimal places (`285000.00` instead of `285000`). The value is the same.
2. Payment history is sorted by real date, which fixes wrong ordering across years.

## 4. How we do it (in steps)

1. **Record today's behaviour.** We save every answer the service gives today, so we can prove later that nothing changed.
2. **Build the new storage next to the old one.** Both exist at the same time.
3. **Copy the data with a dedicated tool.** It takes a backup first, converts every value, checks the result in 12 different ways, and keeps a log of every change. If anything fails, it undoes its work.
4. **Run old and new side by side.** Each request can be answered by both, compared automatically, and any difference is flagged.
5. **Switch gradually.** Old answers → both compared → new answers → new only. Switching back takes one step.
6. **Document everything.** Every decision, with its reasons, alternatives and limitations.

## 5. How we keep it safe

- **Backups before every data step,** checked for completeness.
- **Automatic undo** if any check fails.
- **The old system stays available** as a fallback.
- **Before-and-after evidence** of every response is kept for review.
- **No go-live** unless the data copy is flawless and the side-by-side run shows zero differences.

## 6. Disclaimers and caveats

| # | Caveat | What it means for you |
|---|---|---|
| 1 | **This exercise uses sample data only** (5 customers, 5 loans, 10 payments). | A clean result proves the method, not the outcome on real data. Real data must be rehearsed repeatedly until the migration is flawless. |
| 2 | **Customer SSN data:** no information exists on how it is encrypted. | We keep it exactly as it is so nothing is lost. **This must be resolved with the key owners before any production migration.** |
| 2b | **Four old fields are not carried over** (a borrower record type, copied names and copied SSN last 4 digits), as the specification says. | Once the old system is retired they cannot be recovered. **The data owner must confirm each one before production**; if any drop is a mistake, it is fixed first. |
| 3 | **Existing data-quality problems** (for example payment parts that do not add up to the total). | We do not correct financial data. We record each problem and prove the migration adds none. The business must review them. |
| 4 | **Some records may be rejected** on real data. | Allowed only for non-operational records with an approved reason (duplicate, customer no longer exists, too old to fix). Any rejected active loan or its payments stops go-live. |
| 5 | **Status lists may be incomplete** for real data. | Unknown values are caught and reported, never silently stored. Adding a value is a controlled change. |
| 6 | **Performance figures are indicative.** | Tests are small to keep cost low. Full-size load, backup and soak tests on a masked production copy are recommended before go-live. |
| 7 | **Some known imperfections are kept on purpose** (for example an error code for unknown records), | because changing them could break existing users. They are documented as future improvements. |
| 8 | **Removing the temporary migration tools is documented, not performed,** in this exercise. | All tools, reports and evidence remain available for review. |

## 7. Before production (recommended)

- Resolve the SSN encryption question with the key owners.
- Confirm every dropped field is intended (data owner).
- Purge data whose retention period has expired, under the existing retention process.
- Rehearse the migration on a masked production copy until it is flawless.
- Run full-size performance, backup/restore and side-by-side soak tests.
- Review every logged change and data-quality finding.

## 8. What you get at the end

- A modern, typed data store with enforced links.
- The same service behaviour for users.
- A tested way back.
- A complete evidence pack: before/after responses, migration reports, change logs and the decision record.
