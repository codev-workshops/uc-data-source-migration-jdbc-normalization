# API comparison: 01-modern-persistence-rerun

- Mode: `compare`
- Strictness: `exact`
- Golden files: `src/test/resources/golden/api/`
- Masked volatile fields: `$.timestamp` in error bodies

| Case | Request | Status | Result | Differences |
|---|---|---|---|---|
| loans-list | `GET /api/loans` | 200 | IDENTICAL | 0 |
| loan-LN-2019-00142 | `GET /api/loans/LN-2019-00142` | 200 | IDENTICAL | 0 |
| loan-LN-2020-00398 | `GET /api/loans/LN-2020-00398` | 200 | IDENTICAL | 0 |
| loan-LN-2018-00089 | `GET /api/loans/LN-2018-00089` | 200 | IDENTICAL | 0 |
| loan-LN-2021-00567 | `GET /api/loans/LN-2021-00567` | 200 | IDENTICAL | 0 |
| loan-LN-2017-00034 | `GET /api/loans/LN-2017-00034` | 200 | IDENTICAL | 0 |
| loan-unknown | `GET /api/loans/LN-DOES-NOT-EXIST` | 500 | IDENTICAL | 0 |
| borrowers-list | `GET /api/borrowers` | 200 | IDENTICAL | 0 |
| borrower-B-10001 | `GET /api/borrowers/B-10001` | 200 | IDENTICAL | 0 |
| borrower-B-10002 | `GET /api/borrowers/B-10002` | 200 | IDENTICAL | 0 |
| borrower-B-10003 | `GET /api/borrowers/B-10003` | 200 | IDENTICAL | 0 |
| borrower-B-10004 | `GET /api/borrowers/B-10004` | 200 | IDENTICAL | 0 |
| borrower-B-10005 | `GET /api/borrowers/B-10005` | 200 | IDENTICAL | 0 |
| borrower-unknown | `GET /api/borrowers/B-DOES-NOT-EXIST` | 500 | IDENTICAL | 0 |
| payments-LN-2019-00142 | `GET /api/loans/LN-2019-00142/payments` | 200 | IDENTICAL | 0 |
| payments-LN-2020-00398 | `GET /api/loans/LN-2020-00398/payments` | 200 | IDENTICAL | 0 |
| payments-LN-2018-00089 | `GET /api/loans/LN-2018-00089/payments` | 200 | IDENTICAL | 0 |
| payments-LN-2021-00567 | `GET /api/loans/LN-2021-00567/payments` | 200 | IDENTICAL | 0 |
| payments-LN-2017-00034 | `GET /api/loans/LN-2017-00034/payments` | 200 | IDENTICAL | 0 |
| payments-unknown-loan | `GET /api/loans/LN-DOES-NOT-EXIST/payments` | 200 | IDENTICAL | 0 |

**Total:** 20 cases, 20 identical, 0 failed.
