# S0 baseline: the "before" evidence

Recorded on the original code (`src/main` identical to `main`). Later stories compare against this folder.

| File | What it is |
|---|---|
| `summary.md` | Compare run right after recording: 20 cases, all `IDENTICAL` in `exact` mode |
| `rerun-summary.md` | Second compare run: same result, so response order is stable |
| `actual/<case>.json` | The payload received in the compare run (error bodies contain a live `timestamp`) |
| `legacy-data.sql` | H2 `SCRIPT` export of the legacy tables and seed data |
| `legacy-data.manifest.json` | Row counts, amount totals and row-content SHA-256 per legacy table; checked by `LegacyDataBaselineIT` on every build |
| `surefire/` | JUnit XML reports of the compare run |

The golden files themselves are in `src/test/resources/golden/api/` and are never re-recorded (ADR-11).
