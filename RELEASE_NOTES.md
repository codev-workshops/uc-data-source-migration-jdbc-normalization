# Release Notes

## Unreleased — legacy → modern datasource migration

### Breaking change (approved): unknown IDs return 404 instead of 500

`GET /api/loans/{id}` and `GET /api/borrowers/{id}` used to return **HTTP 500** for an unknown id
(an uncaught `RuntimeException`). They now return **HTTP 404** with this body:

```json
{
  "timestamp": "2026-12-11T12:00:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Loan not found: LN-0000-00000",
  "path": "/api/loans/LN-0000-00000"
}
```

All error responses (404 unknown route, 405 unsupported method, 409 migration already running, 500) use
the same shape. API consumers that treated 500 as "not found" must switch to 404.

Unchanged: `GET /api/loans/{loanId}/payments` still returns `200 []` for an unknown loan.

### Other changes

- Response bodies of all five endpoints are unchanged. Numbers from the modern datasource carry the
  column's fixed scale (e.g. `originalAmount` `285000.00` instead of `285000`); the values are equal.
- OpenAPI docs: `/v3/api-docs` (JSON) and `/swagger-ui/index.html`.
- README route fixed: payment history is `GET /api/loans/{loanId}/payments`.
- New flag `app.datasource.mode=legacy|modern|dual-read`. See `DATA_SOURCE_MIGRATION_NOTES.md`.
