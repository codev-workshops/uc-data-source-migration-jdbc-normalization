# S3B stage 4: `MODERN_ONLY`

`mode=migration`, route `MODERN_ONLY` (modern only, returns modern, no comparison), switched at runtime on the shared test server by `Stage4*IT`
(`DiscrepancyGateIT`). The 20 golden cases are compared with `docs/test-reports/00-baseline/`, strictness `approved`.

| Folder / file | What it is |
|---|---|
| `summary.md` | 20/20 after removing 15 × ID1, 0 × ID2; zero `MIGRATION_DISCREPANCY` ERRORs (asserted) |
| `approved-differences.md` | Every accepted difference with its rule |
| `actual/<case>.json`, `diff/` | Payloads received and any differences |
| `surefire/` | JUnit XML of the full `./mvnw clean verify`: 70 unit + 144 integration tests, 0 failures |
| `manual-jar-run/` | Packaged jar on a fresh file database: `--migrate`, then one `mode=migration` server switched through all 4 routes and back from the admin port (see below) |

Manual run (`manual-jar-run/manual-run.txt`): `/admin` on the public port and `/api` on the admin port are 404; a POST
without the token or from another Origin is 403. Body hashes are identical for `LEGACY_ONLY`, `BOTH_RETURN_LEGACY` and
the final `LEGACY_ONLY` (and for both modern routes); only the unknown-loan 500 differs, by its `timestamp`.
0 `MIGRATION_DISCREPANCY` ERROR lines, 14 approved ID1 lines; integrity run passed all 14 checks (`integrity.json`);
`admin-audit.log` holds the 8 audited admin actions and rejected attempts (token masked).
