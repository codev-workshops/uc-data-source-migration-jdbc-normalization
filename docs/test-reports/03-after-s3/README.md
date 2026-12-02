# S3: typed modern service, "after" evidence

The 20 golden cases replayed on the S3 code and compared with `docs/test-reports/00-baseline/`.

| Folder / file | What it is |
|---|---|
| `legacy-exact/summary.md`, `rerun-summary.md` | `mode=legacy`, `exact`: 20/20 `IDENTICAL`, two runs |
| `modern-approved/summary.md`, `rerun-summary.md` | `mode=modern` after `--migrate` on the seed data, `approved`: 20/20 `IDENTICAL` once ID1/ID2 are removed, two runs |
| `modern-approved/approved-differences.md` | Every difference accepted, with its rule: 15 × ID1 (`originalAmount` scale, e.g. `285000` → `285000.00`), 0 × ID2 (seed payments do not cross a year) |
| `*/actual/<case>.json` | Payloads received |
| `surefire/` | JUnit XML reports of the full `./mvnw verify` (117 tests, 0 failures) |

Manual run of the packaged jar on a fresh file database: `mode=modern` before `--migrate` exits 1 with
"MODERN schema has no data. Run 'java -jar loan-service.jar --migrate' first, or start with mode=legacy.";
`--migrate` exits 0; `mode=modern` serves `originalAmount: 285000.00`, payments newest first, unknown loan 500;
restarting with `mode=legacy` serves `originalAmount: 285000` again.
