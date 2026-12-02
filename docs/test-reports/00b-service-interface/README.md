# S0B: service interface and legacy move, "after" evidence

Golden replay on the S0B code (`mode=legacy`), compared with `docs/test-reports/00-baseline/` in `exact` mode.

| File | What it is |
|---|---|
| `summary.md` | Compare run: 20 cases, all `IDENTICAL` |
| `rerun-summary.md` | Second compare run: same result |
| `actual/<case>.json` | Payloads received; equal to `00-baseline/actual/` apart from the error-body `timestamp` |
| `surefire/` | JUnit XML reports of the run |
