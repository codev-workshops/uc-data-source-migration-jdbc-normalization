# S3B stage 3: `BOTH_RETURN_MODERN`

`mode=migration`, route `BOTH_RETURN_MODERN` (both run and are compared, returns modern), switched at runtime on the shared test server by `Stage3*IT`
(`DiscrepancyGateIT`). The 20 golden cases are compared with `docs/test-reports/00-baseline/`, strictness `approved`.

| Folder / file | What it is |
|---|---|
| `summary.md` | 20/20 after removing 15 × ID1, 0 × ID2; zero `MIGRATION_DISCREPANCY` ERRORs (asserted) |
| `approved-differences.md` | Every accepted difference with its rule |
| `actual/<case>.json`, `diff/` | Payloads received and any differences |
