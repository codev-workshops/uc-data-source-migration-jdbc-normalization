-- =============================================================================
-- Legacy vs modern reconciliation (Task 2 and bonus B2). Used by MigrationReconciliation; every query
-- also runs as is in the H2 console of loandb, because both schemas are in one database (AS1).
-- =============================================================================

-- name: i1-modern-counts
SELECT 'borrowers' AS table_name, COUNT(*) AS row_count FROM MODERN.borrowers
UNION ALL SELECT 'loan_products', COUNT(*) FROM MODERN.loan_products
UNION ALL SELECT 'loan_accounts', COUNT(*) FROM MODERN.loan_accounts
UNION ALL SELECT 'payments', COUNT(*) FROM MODERN.payments;

-- name: i2-modern-totals
SELECT 'borrowers.annual_income' AS amount_column, COALESCE(SUM(annual_income), 0) AS total FROM MODERN.borrowers
UNION ALL SELECT 'loan_products.min_amount', COALESCE(SUM(min_amount), 0) FROM MODERN.loan_products
UNION ALL SELECT 'loan_products.max_amount', COALESCE(SUM(max_amount), 0) FROM MODERN.loan_products
UNION ALL SELECT 'loan_accounts.original_amount', COALESCE(SUM(original_amount), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.current_balance', COALESCE(SUM(current_balance), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.interest_rate', COALESCE(SUM(interest_rate), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.monthly_payment', COALESCE(SUM(monthly_payment), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.escrow_balance', COALESCE(SUM(escrow_balance), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.ltv_percent', COALESCE(SUM(ltv_percent), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'loan_accounts.appraised_value', COALESCE(SUM(appraised_value), 0) FROM MODERN.loan_accounts
UNION ALL SELECT 'payments.total_amount', COALESCE(SUM(total_amount), 0) FROM MODERN.payments
UNION ALL SELECT 'payments.principal_amount', COALESCE(SUM(principal_amount), 0) FROM MODERN.payments
UNION ALL SELECT 'payments.interest_amount', COALESCE(SUM(interest_amount), 0) FROM MODERN.payments
UNION ALL SELECT 'payments.escrow_amount', COALESCE(SUM(escrow_amount), 0) FROM MODERN.payments
UNION ALL SELECT 'payments.late_fee', COALESCE(SUM(late_fee), 0) FROM MODERN.payments;

-- name: i3-modern-code-counts
SELECT 'borrowers.status' AS code_column, status AS code_value, COUNT(*) AS row_count FROM MODERN.borrowers GROUP BY status
UNION ALL SELECT 'loan_products.is_active', CAST(is_active AS VARCHAR), COUNT(*) FROM MODERN.loan_products GROUP BY is_active
UNION ALL SELECT 'loan_accounts.status', status, COUNT(*) FROM MODERN.loan_accounts GROUP BY status
UNION ALL SELECT 'payments.type', type, COUNT(*) FROM MODERN.payments GROUP BY type
UNION ALL SELECT 'payments.status', status, COUNT(*) FROM MODERN.payments GROUP BY status;

-- name: i4-missing-references
SELECT 'loan_accounts.borrower_id' AS reference, COUNT(*) AS missing
  FROM MODERN.loan_accounts l LEFT JOIN MODERN.borrowers b ON b.id = l.borrower_id WHERE b.id IS NULL
UNION ALL SELECT 'loan_accounts.product_id', COUNT(*)
  FROM MODERN.loan_accounts l LEFT JOIN MODERN.loan_products p ON p.id = l.product_id WHERE p.id IS NULL
UNION ALL SELECT 'payments.loan_account_id', COUNT(*)
  FROM MODERN.payments p LEFT JOIN MODERN.loan_accounts l ON l.id = p.loan_account_id WHERE l.id IS NULL;

-- name: i5-blank-required
SELECT 'borrowers' AS table_name, external_id AS natural_key FROM MODERN.borrowers
 WHERE TRIM(external_id) = '' OR TRIM(first_name) = '' OR TRIM(last_name) = '' OR status IS NULL
UNION ALL SELECT 'loan_products', code FROM MODERN.loan_products
 WHERE TRIM(code) = '' OR TRIM(name) = '' OR TRIM(type) = '' OR TRIM(rate_type) = '' OR is_active IS NULL
UNION ALL SELECT 'loan_accounts', account_number FROM MODERN.loan_accounts
 WHERE TRIM(account_number) = '' OR status IS NULL
UNION ALL SELECT 'payments', payment_id FROM MODERN.payments
 WHERE TRIM(payment_id) = '';

-- name: i6-borrowers
SELECT external_id, first_name, last_name, middle_initial, ssn_hash, date_of_birth, address_line1, address_line2,
       city, state, zip_code, phone, email, credit_score, employment_status, annual_income, status, created_at, updated_at
  FROM MODERN.borrowers;

-- name: i6-loan_products
SELECT code, name, type, term_months, rate_type, min_amount, max_amount, is_active, effective_date, expiration_date
  FROM MODERN.loan_products;

-- name: i6-loan_accounts
SELECT l.account_number, b.external_id AS borrower_key, p.code AS product_key, l.original_amount, l.current_balance,
       l.interest_rate, l.term_months, l.monthly_payment, l.origination_date, l.maturity_date, l.first_payment_date,
       l.next_payment_date, l.status, l.delinquency_days, l.escrow_balance, l.ltv_percent, l.property_address,
       l.property_city, l.property_state, l.property_zip, l.property_type, l.appraised_value, l.created_at, l.updated_at
  FROM MODERN.loan_accounts l
  JOIN MODERN.borrowers b ON b.id = l.borrower_id
  JOIN MODERN.loan_products p ON p.id = l.product_id;

-- name: i6-payments
SELECT p.id, p.payment_id, l.account_number AS loan_key, p.payment_date, p.total_amount, p.principal_amount,
       p.interest_amount, p.escrow_amount, p.late_fee, p.type, p.status, p.received_date, p.processed_date,
       p.created_at, p.updated_at
  FROM MODERN.payments p
  JOIN MODERN.loan_accounts l ON l.id = p.loan_account_id;

-- name: i9-identity
SELECT c.TABLE_NAME AS table_name, c.IDENTITY_BASE AS next_id,
       CASE c.TABLE_NAME
         WHEN 'BORROWERS' THEN (SELECT COALESCE(MAX(id), 0) FROM MODERN.borrowers)
         WHEN 'LOAN_PRODUCTS' THEN (SELECT COALESCE(MAX(id), 0) FROM MODERN.loan_products)
         WHEN 'LOAN_ACCOUNTS' THEN (SELECT COALESCE(MAX(id), 0) FROM MODERN.loan_accounts)
         ELSE (SELECT COALESCE(MAX(id), 0) FROM MODERN.payments)
       END AS max_id
  FROM INFORMATION_SCHEMA.COLUMNS c
 WHERE c.TABLE_SCHEMA = 'MODERN' AND c.IS_IDENTITY = 'YES'
   AND c.TABLE_NAME IN ('BORROWERS', 'LOAN_PRODUCTS', 'LOAN_ACCOUNTS', 'PAYMENTS');

-- name: i11-wrong-parent
SELECT 'loan_accounts' AS table_name, l.account_number AS natural_key, 'borrower or product differs from legacy' AS problem
  FROM MODERN.loan_accounts l
  JOIN MODERN.borrowers b ON b.id = l.borrower_id
  JOIN MODERN.loan_products p ON p.id = l.product_id
  JOIN LEGACY.CDW_LN_ACCT a ON TRIM(a.LN_ACCT_NBR) = l.account_number
 WHERE TRIM(a.BORR_ID) <> b.external_id OR TRIM(a.PROD_CD) <> p.code
UNION ALL
SELECT 'payments', p.payment_id, 'loan differs from legacy'
  FROM MODERN.payments p
  JOIN MODERN.loan_accounts l ON l.id = p.loan_account_id
  JOIN LEGACY.CDW_PMT_HIST h ON TRIM(h.PMT_SEQ_NBR) = p.payment_id
 WHERE TRIM(h.LN_ACCT_NBR) <> l.account_number
UNION ALL
SELECT 'loan_accounts', l.account_number, 'no legacy row'
  FROM MODERN.loan_accounts l
 WHERE NOT EXISTS (SELECT 1 FROM LEGACY.CDW_LN_ACCT a WHERE TRIM(a.LN_ACCT_NBR) = l.account_number)
UNION ALL
SELECT 'payments', p.payment_id, 'no legacy row'
  FROM MODERN.payments p
 WHERE NOT EXISTS (SELECT 1 FROM LEGACY.CDW_PMT_HIST h WHERE TRIM(h.PMT_SEQ_NBR) = p.payment_id);
