# S1: modern persistence, "after" evidence

Golden replay on the S1 code (`mode=legacy`, legacy now served by its own data source on schema `LEGACY`), compared with `docs/test-reports/00-baseline/` in `exact` mode.

| File | What it is |
|---|---|
| `summary.md` | Compare run: 20 cases, all `IDENTICAL` |
| `rerun-summary.md` | Second compare run: same result |
| `actual/<case>.json` | Payloads received |
| `surefire/` | JUnit XML reports, including the schema, constraint and persistence tests |
