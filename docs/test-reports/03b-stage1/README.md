# S3B stage 1: `LEGACY_ONLY`

`mode=migration`, route `LEGACY_ONLY` (legacy only, returns legacy), switched at runtime on the shared test server by `Stage1*IT`
(`DiscrepancyGateIT`). The 20 golden cases are compared with `docs/test-reports/00-baseline/`, strictness `exact`.

| Folder / file | What it is |
|---|---|
| `summary.md` | 20/20 `IDENTICAL`; zero `MIGRATION_DISCREPANCY` ERRORs (asserted) |
| `actual/<case>.json`, `diff/` | Payloads received and any differences |
