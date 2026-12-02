# S2 migration evidence

- `seed-run/`: first `--migrate` on a fresh database. Exit 0, 5 borrowers, 5 products, 5 loans, 10 payments,
  zero rejections, KL9, D4, I1-I11 and DQ1 passed, payment identity restarted at `2025120006`,
  change log holds only the 11 baseline `DATA_QUALITY` lines.
- Second run (not kept): the same command again. Exit 0, 25 rows `ALREADY_MIGRATED_SKIPPED`, nothing inserted.
- API: `mode=legacy` still matches all 20 golden responses exactly (`ApiRegressionIT`, `LegacyModeWithoutMigrationTest`).
- Full `./mvnw verify`: 52 unit tests and 36 integration tests, all passed.
