# S3B stage 2: `BOTH_RETURN_LEGACY`

`mode=migration`, route `BOTH_RETURN_LEGACY` (both run and are compared, returns legacy), switched at runtime on the shared test server by `Stage2*IT`
(`DiscrepancyGateIT`). The 20 golden cases are compared with `docs/test-reports/00-baseline/`, strictness `exact`.

| Folder / file | What it is |
|---|---|
| `summary.md` | 20/20 `IDENTICAL`; zero `MIGRATION_DISCREPANCY` ERRORs (asserted) |
| `actual/<case>.json`, `diff/` | Payloads received and any differences |
