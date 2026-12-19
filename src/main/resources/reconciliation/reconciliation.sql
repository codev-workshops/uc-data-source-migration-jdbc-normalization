-- =============================================================================
-- LEGACY vs MODERN RECONCILIATION QUERIES (H2)
-- =============================================================================
-- Compares the legacy CDW_* tables with the modern normalized tables after
-- LegacyDataMigrationService has run. Paste into the H2 console
-- (http://localhost:8080/h2-console, JDBC URL jdbc:h2:mem:legacydw, user sa)
-- or run individual blocks. ReconciliationQueriesTest runs every block.
--
-- Each block starts with "-- @check <id> <kind>":
--   CHECK   returns no rows when legacy and modern agree. Each row is a problem.
--   SUMMARY always returns rows: side-by-side figures for a human to read.
--   INFO    findings to review that are not migration errors (expected rows noted).
--
-- Legacy values are converted with the same rules as LegacyValueParser:
--   text      NULLIF(TRIM(x), '')                  blank -> NULL
--   amount    commas removed, then DECIMAL         '1,487.02' -> 1487.02
--   decimal   DECIMAL / integer INTEGER
--   date      PARSEDATETIME(x, 'MM/dd/yyyy')       timestamps are that date at midnight
--   codes     expanded per data/mappings/column_mappings.md, unknown codes kept as-is
-- Numbers are compared by value (285000 = 285000.00). Legacy keys are trimmed.
-- Conversions assume the legacy value parses. Rows the migration rejected are
-- reported by C2 (missing in modern) and explained by C7_legacy_values_migration_would_reject.
-- H2-specific functions: PARSEDATETIME, REGEXP_LIKE.
-- =============================================================================

-- @check C1_row_counts SUMMARY
-- Row counts per table pair. Expected on the seed data: 5 / 5 / 5 / 10, difference 0.
WITH counts(modern_table, legacy_rows, modern_rows) AS (
    SELECT 'borrowers', (SELECT COUNT(*) FROM CDW_BORR_MSTR), (SELECT COUNT(*) FROM borrowers) UNION ALL
    SELECT 'loan_products', (SELECT COUNT(*) FROM CDW_LN_PROD), (SELECT COUNT(*) FROM loan_products) UNION ALL
    SELECT 'loan_accounts', (SELECT COUNT(*) FROM CDW_LN_ACCT), (SELECT COUNT(*) FROM loan_accounts) UNION ALL
    SELECT 'payments', (SELECT COUNT(*) FROM CDW_PMT_HIST), (SELECT COUNT(*) FROM payments)
)
SELECT modern_table, legacy_rows, modern_rows, modern_rows - legacy_rows AS difference
FROM counts
ORDER BY modern_table;

-- @check C1_row_count_mismatch CHECK
-- Table pairs whose row counts differ.
WITH counts(modern_table, legacy_rows, modern_rows) AS (
    SELECT 'borrowers', (SELECT COUNT(*) FROM CDW_BORR_MSTR), (SELECT COUNT(*) FROM borrowers) UNION ALL
    SELECT 'loan_products', (SELECT COUNT(*) FROM CDW_LN_PROD), (SELECT COUNT(*) FROM loan_products) UNION ALL
    SELECT 'loan_accounts', (SELECT COUNT(*) FROM CDW_LN_ACCT), (SELECT COUNT(*) FROM loan_accounts) UNION ALL
    SELECT 'payments', (SELECT COUNT(*) FROM CDW_PMT_HIST), (SELECT COUNT(*) FROM payments)
)
SELECT modern_table, legacy_rows, modern_rows, modern_rows - legacy_rows AS difference
FROM counts
WHERE modern_rows <> legacy_rows
ORDER BY modern_table;

-- @check C2_missing_or_extra_rows CHECK
-- Rows present on one side only, matched by natural key
-- (BORR_ID = external_id, PROD_CD = code, LN_ACCT_NBR = account_number, PMT_SEQ_NBR = external_id).
-- EXCEPT keeps this linear: a join on TRIM(legacy key) cannot use the primary-key index.
SELECT 'borrowers' AS modern_table, natural_key, 'missing in modern' AS problem
FROM (SELECT TRIM(BORR_ID) AS natural_key FROM CDW_BORR_MSTR EXCEPT SELECT external_id FROM borrowers)
UNION ALL
SELECT 'borrowers', natural_key, 'extra in modern (no legacy row)'
FROM (SELECT external_id AS natural_key FROM borrowers EXCEPT SELECT TRIM(BORR_ID) FROM CDW_BORR_MSTR)
UNION ALL
SELECT 'loan_products' AS modern_table, natural_key, 'missing in modern' AS problem
FROM (SELECT TRIM(PROD_CD) AS natural_key FROM CDW_LN_PROD EXCEPT SELECT code FROM loan_products)
UNION ALL
SELECT 'loan_products', natural_key, 'extra in modern (no legacy row)'
FROM (SELECT code AS natural_key FROM loan_products EXCEPT SELECT TRIM(PROD_CD) FROM CDW_LN_PROD)
UNION ALL
SELECT 'loan_accounts' AS modern_table, natural_key, 'missing in modern' AS problem
FROM (SELECT TRIM(LN_ACCT_NBR) AS natural_key FROM CDW_LN_ACCT EXCEPT SELECT account_number FROM loan_accounts)
UNION ALL
SELECT 'loan_accounts', natural_key, 'extra in modern (no legacy row)'
FROM (SELECT account_number AS natural_key FROM loan_accounts EXCEPT SELECT TRIM(LN_ACCT_NBR) FROM CDW_LN_ACCT)
UNION ALL
SELECT 'payments' AS modern_table, natural_key, 'missing in modern' AS problem
FROM (SELECT TRIM(PMT_SEQ_NBR) AS natural_key FROM CDW_PMT_HIST EXCEPT SELECT external_id FROM payments)
UNION ALL
SELECT 'payments', natural_key, 'extra in modern (no legacy row)'
FROM (SELECT external_id AS natural_key FROM payments EXCEPT SELECT TRIM(PMT_SEQ_NBR) FROM CDW_PMT_HIST)
ORDER BY 1, 2;

-- @check C3_borrowers_columns CHECK
-- Every borrowers column equals its converted CDW_BORR_MSTR value. One row per differing field.
WITH pair AS (
    SELECT TRIM(l.BORR_ID) AS natural_key,
        NULLIF(TRIM(l.BORR_FST_NM), '') AS l_first_name, m.first_name AS m_first_name,
        NULLIF(TRIM(l.BORR_LST_NM), '') AS l_last_name, m.last_name AS m_last_name,
        NULLIF(TRIM(l.BORR_MID_INIT), '') AS l_middle_initial, m.middle_initial AS m_middle_initial,
        NULLIF(TRIM(l.BORR_SSN_ENCR), '') AS l_ssn_hash, m.ssn_hash AS m_ssn_hash,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.BORR_DOB_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_date_of_birth, m.date_of_birth AS m_date_of_birth,
        NULLIF(TRIM(l.BORR_ADDR_LN1), '') AS l_address_line1, m.address_line1 AS m_address_line1,
        NULLIF(TRIM(l.BORR_ADDR_LN2), '') AS l_address_line2, m.address_line2 AS m_address_line2,
        NULLIF(TRIM(l.BORR_CTY_NM), '') AS l_city, m.city AS m_city,
        NULLIF(TRIM(l.BORR_ST_CD), '') AS l_state, m.state AS m_state,
        NULLIF(TRIM(l.BORR_ZIP_CD), '') AS l_zip_code, m.zip_code AS m_zip_code,
        NULLIF(TRIM(l.BORR_PH_NBR), '') AS l_phone, m.phone AS m_phone,
        NULLIF(TRIM(l.BORR_EMAIL_ADDR), '') AS l_email, m.email AS m_email,
        CAST(NULLIF(TRIM(l.BORR_CRDT_SCR), '') AS INTEGER) AS l_credit_score, m.credit_score AS m_credit_score,
        NULLIF(TRIM(l.BORR_EMP_STAT), '') AS l_employment_status, m.employment_status AS m_employment_status,
        CAST(REPLACE(NULLIF(TRIM(l.BORR_ANN_INCM), ''), ',', '') AS DECIMAL(20, 6)) AS l_annual_income, m.annual_income AS m_annual_income,
        CASE NULLIF(TRIM(l.BORR_STAT_CD), '') WHEN 'ACT' THEN 'ACTIVE' WHEN 'INA' THEN 'INACTIVE' ELSE NULLIF(TRIM(l.BORR_STAT_CD), '') END AS l_status, m.status AS m_status,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.BORR_CRET_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_created_at, m.created_at AS m_created_at,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.BORR_UPDT_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_updated_at, m.updated_at AS m_updated_at
    FROM CDW_BORR_MSTR l JOIN borrowers m ON m.external_id = TRIM(l.BORR_ID)
)
SELECT natural_key, 'first_name' AS modern_column, CAST(l_first_name AS VARCHAR) AS legacy_value, CAST(m_first_name AS VARCHAR) AS modern_value FROM pair WHERE l_first_name IS DISTINCT FROM m_first_name
UNION ALL
SELECT natural_key, 'last_name', CAST(l_last_name AS VARCHAR), CAST(m_last_name AS VARCHAR) FROM pair WHERE l_last_name IS DISTINCT FROM m_last_name
UNION ALL
SELECT natural_key, 'middle_initial', CAST(l_middle_initial AS VARCHAR), CAST(m_middle_initial AS VARCHAR) FROM pair WHERE l_middle_initial IS DISTINCT FROM m_middle_initial
UNION ALL
SELECT natural_key, 'ssn_hash', '<redacted>', '<redacted>' FROM pair WHERE l_ssn_hash IS DISTINCT FROM m_ssn_hash
UNION ALL
SELECT natural_key, 'date_of_birth', CAST(l_date_of_birth AS VARCHAR), CAST(m_date_of_birth AS VARCHAR) FROM pair WHERE l_date_of_birth IS DISTINCT FROM m_date_of_birth
UNION ALL
SELECT natural_key, 'address_line1', CAST(l_address_line1 AS VARCHAR), CAST(m_address_line1 AS VARCHAR) FROM pair WHERE l_address_line1 IS DISTINCT FROM m_address_line1
UNION ALL
SELECT natural_key, 'address_line2', CAST(l_address_line2 AS VARCHAR), CAST(m_address_line2 AS VARCHAR) FROM pair WHERE l_address_line2 IS DISTINCT FROM m_address_line2
UNION ALL
SELECT natural_key, 'city', CAST(l_city AS VARCHAR), CAST(m_city AS VARCHAR) FROM pair WHERE l_city IS DISTINCT FROM m_city
UNION ALL
SELECT natural_key, 'state', CAST(l_state AS VARCHAR), CAST(m_state AS VARCHAR) FROM pair WHERE l_state IS DISTINCT FROM m_state
UNION ALL
SELECT natural_key, 'zip_code', CAST(l_zip_code AS VARCHAR), CAST(m_zip_code AS VARCHAR) FROM pair WHERE l_zip_code IS DISTINCT FROM m_zip_code
UNION ALL
SELECT natural_key, 'phone', CAST(l_phone AS VARCHAR), CAST(m_phone AS VARCHAR) FROM pair WHERE l_phone IS DISTINCT FROM m_phone
UNION ALL
SELECT natural_key, 'email', CAST(l_email AS VARCHAR), CAST(m_email AS VARCHAR) FROM pair WHERE l_email IS DISTINCT FROM m_email
UNION ALL
SELECT natural_key, 'credit_score', CAST(l_credit_score AS VARCHAR), CAST(m_credit_score AS VARCHAR) FROM pair WHERE l_credit_score IS DISTINCT FROM m_credit_score
UNION ALL
SELECT natural_key, 'employment_status', CAST(l_employment_status AS VARCHAR), CAST(m_employment_status AS VARCHAR) FROM pair WHERE l_employment_status IS DISTINCT FROM m_employment_status
UNION ALL
SELECT natural_key, 'annual_income', CAST(l_annual_income AS VARCHAR), CAST(m_annual_income AS VARCHAR) FROM pair WHERE l_annual_income IS DISTINCT FROM m_annual_income
UNION ALL
SELECT natural_key, 'status', CAST(l_status AS VARCHAR), CAST(m_status AS VARCHAR) FROM pair WHERE l_status IS DISTINCT FROM m_status
UNION ALL
SELECT natural_key, 'created_at', CAST(l_created_at AS VARCHAR), CAST(m_created_at AS VARCHAR) FROM pair WHERE l_created_at IS DISTINCT FROM m_created_at
UNION ALL
SELECT natural_key, 'updated_at', CAST(l_updated_at AS VARCHAR), CAST(m_updated_at AS VARCHAR) FROM pair WHERE l_updated_at IS DISTINCT FROM m_updated_at
ORDER BY 1, 2;

-- @check C3_loan_products_columns CHECK
-- Every loan_products column equals its converted CDW_LN_PROD value. One row per differing field.
WITH pair AS (
    SELECT TRIM(l.PROD_CD) AS natural_key,
        NULLIF(TRIM(l.PROD_DESC_TXT), '') AS l_name, m.name AS m_name,
        NULLIF(TRIM(l.PROD_TYP_CD), '') AS l_type, m.type AS m_type,
        CAST(NULLIF(TRIM(l.PROD_TERM_MOS), '') AS INTEGER) AS l_term_months, m.term_months AS m_term_months,
        NULLIF(TRIM(l.PROD_RT_TYP), '') AS l_rate_type, m.rate_type AS m_rate_type,
        CAST(REPLACE(NULLIF(TRIM(l.PROD_MIN_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_min_amount, m.min_amount AS m_min_amount,
        CAST(REPLACE(NULLIF(TRIM(l.PROD_MAX_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_max_amount, m.max_amount AS m_max_amount,
        CASE NULLIF(TRIM(l.PROD_STAT_CD), '') WHEN 'ACT' THEN TRUE WHEN 'INA' THEN FALSE END AS l_is_active, m.is_active AS m_is_active,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PROD_EFF_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_effective_date, m.effective_date AS m_effective_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PROD_EXP_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_expiration_date, m.expiration_date AS m_expiration_date
    FROM CDW_LN_PROD l JOIN loan_products m ON m.code = TRIM(l.PROD_CD)
)
SELECT natural_key, 'name' AS modern_column, CAST(l_name AS VARCHAR) AS legacy_value, CAST(m_name AS VARCHAR) AS modern_value FROM pair WHERE l_name IS DISTINCT FROM m_name
UNION ALL
SELECT natural_key, 'type', CAST(l_type AS VARCHAR), CAST(m_type AS VARCHAR) FROM pair WHERE l_type IS DISTINCT FROM m_type
UNION ALL
SELECT natural_key, 'term_months', CAST(l_term_months AS VARCHAR), CAST(m_term_months AS VARCHAR) FROM pair WHERE l_term_months IS DISTINCT FROM m_term_months
UNION ALL
SELECT natural_key, 'rate_type', CAST(l_rate_type AS VARCHAR), CAST(m_rate_type AS VARCHAR) FROM pair WHERE l_rate_type IS DISTINCT FROM m_rate_type
UNION ALL
SELECT natural_key, 'min_amount', CAST(l_min_amount AS VARCHAR), CAST(m_min_amount AS VARCHAR) FROM pair WHERE l_min_amount IS DISTINCT FROM m_min_amount
UNION ALL
SELECT natural_key, 'max_amount', CAST(l_max_amount AS VARCHAR), CAST(m_max_amount AS VARCHAR) FROM pair WHERE l_max_amount IS DISTINCT FROM m_max_amount
UNION ALL
SELECT natural_key, 'is_active', CAST(l_is_active AS VARCHAR), CAST(m_is_active AS VARCHAR) FROM pair WHERE l_is_active IS DISTINCT FROM m_is_active
UNION ALL
SELECT natural_key, 'effective_date', CAST(l_effective_date AS VARCHAR), CAST(m_effective_date AS VARCHAR) FROM pair WHERE l_effective_date IS DISTINCT FROM m_effective_date
UNION ALL
SELECT natural_key, 'expiration_date', CAST(l_expiration_date AS VARCHAR), CAST(m_expiration_date AS VARCHAR) FROM pair WHERE l_expiration_date IS DISTINCT FROM m_expiration_date
ORDER BY 1, 2;

-- @check C3_loan_accounts_columns CHECK
-- Every loan_accounts column equals its converted CDW_LN_ACCT value. One row per differing field.
WITH pair AS (
    SELECT TRIM(l.LN_ACCT_NBR) AS natural_key,
        CAST(REPLACE(NULLIF(TRIM(l.LN_ORIG_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_original_amount, m.original_amount AS m_original_amount,
        CAST(REPLACE(NULLIF(TRIM(l.LN_CURR_BAL), ''), ',', '') AS DECIMAL(20, 6)) AS l_current_balance, m.current_balance AS m_current_balance,
        CAST(NULLIF(TRIM(l.LN_INT_RT), '') AS DECIMAL(20, 6)) AS l_interest_rate, m.interest_rate AS m_interest_rate,
        CAST(NULLIF(TRIM(l.LN_TERM_MOS), '') AS INTEGER) AS l_term_months, m.term_months AS m_term_months,
        CAST(REPLACE(NULLIF(TRIM(l.LN_PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_monthly_payment, m.monthly_payment AS m_monthly_payment,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_ORIG_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_origination_date, m.origination_date AS m_origination_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_MAT_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_maturity_date, m.maturity_date AS m_maturity_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_1ST_PMT_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_first_payment_date, m.first_payment_date AS m_first_payment_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_NXT_PMT_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_next_payment_date, m.next_payment_date AS m_next_payment_date,
        CASE NULLIF(TRIM(l.LN_STAT_CD), '') WHEN 'ACT' THEN 'ACTIVE' WHEN 'CLO' THEN 'CLOSED' WHEN 'DFT' THEN 'DEFAULT' WHEN 'FRB' THEN 'FORBEARANCE' ELSE NULLIF(TRIM(l.LN_STAT_CD), '') END AS l_status, m.status AS m_status,
        CAST(NULLIF(TRIM(l.LN_DLQ_DAYS), '') AS INTEGER) AS l_delinquency_days, m.delinquency_days AS m_delinquency_days,
        CAST(REPLACE(NULLIF(TRIM(l.LN_ESCROW_BAL), ''), ',', '') AS DECIMAL(20, 6)) AS l_escrow_balance, m.escrow_balance AS m_escrow_balance,
        CAST(NULLIF(TRIM(l.LN_LTV_PCT), '') AS DECIMAL(20, 6)) AS l_ltv_percent, m.ltv_percent AS m_ltv_percent,
        NULLIF(TRIM(l.PROP_ADDR_LN1), '') AS l_property_address, m.property_address AS m_property_address,
        NULLIF(TRIM(l.PROP_CTY_NM), '') AS l_property_city, m.property_city AS m_property_city,
        NULLIF(TRIM(l.PROP_ST_CD), '') AS l_property_state, m.property_state AS m_property_state,
        NULLIF(TRIM(l.PROP_ZIP_CD), '') AS l_property_zip, m.property_zip AS m_property_zip,
        CASE NULLIF(TRIM(l.PROP_TYP_CD), '') WHEN 'SFR' THEN 'Single Family' WHEN 'CND' THEN 'Condominium' WHEN 'MFR' THEN 'Multi-Family' WHEN 'TWN' THEN 'Townhouse' ELSE NULLIF(TRIM(l.PROP_TYP_CD), '') END AS l_property_type, m.property_type AS m_property_type,
        CAST(REPLACE(NULLIF(TRIM(l.PROP_APRS_VAL), ''), ',', '') AS DECIMAL(20, 6)) AS l_appraised_value, m.appraised_value AS m_appraised_value,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_CRET_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_created_at, m.created_at AS m_created_at,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.LN_UPDT_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_updated_at, m.updated_at AS m_updated_at
    FROM CDW_LN_ACCT l JOIN loan_accounts m ON m.account_number = TRIM(l.LN_ACCT_NBR)
)
SELECT natural_key, 'original_amount' AS modern_column, CAST(l_original_amount AS VARCHAR) AS legacy_value, CAST(m_original_amount AS VARCHAR) AS modern_value FROM pair WHERE l_original_amount IS DISTINCT FROM m_original_amount
UNION ALL
SELECT natural_key, 'current_balance', CAST(l_current_balance AS VARCHAR), CAST(m_current_balance AS VARCHAR) FROM pair WHERE l_current_balance IS DISTINCT FROM m_current_balance
UNION ALL
SELECT natural_key, 'interest_rate', CAST(l_interest_rate AS VARCHAR), CAST(m_interest_rate AS VARCHAR) FROM pair WHERE l_interest_rate IS DISTINCT FROM m_interest_rate
UNION ALL
SELECT natural_key, 'term_months', CAST(l_term_months AS VARCHAR), CAST(m_term_months AS VARCHAR) FROM pair WHERE l_term_months IS DISTINCT FROM m_term_months
UNION ALL
SELECT natural_key, 'monthly_payment', CAST(l_monthly_payment AS VARCHAR), CAST(m_monthly_payment AS VARCHAR) FROM pair WHERE l_monthly_payment IS DISTINCT FROM m_monthly_payment
UNION ALL
SELECT natural_key, 'origination_date', CAST(l_origination_date AS VARCHAR), CAST(m_origination_date AS VARCHAR) FROM pair WHERE l_origination_date IS DISTINCT FROM m_origination_date
UNION ALL
SELECT natural_key, 'maturity_date', CAST(l_maturity_date AS VARCHAR), CAST(m_maturity_date AS VARCHAR) FROM pair WHERE l_maturity_date IS DISTINCT FROM m_maturity_date
UNION ALL
SELECT natural_key, 'first_payment_date', CAST(l_first_payment_date AS VARCHAR), CAST(m_first_payment_date AS VARCHAR) FROM pair WHERE l_first_payment_date IS DISTINCT FROM m_first_payment_date
UNION ALL
SELECT natural_key, 'next_payment_date', CAST(l_next_payment_date AS VARCHAR), CAST(m_next_payment_date AS VARCHAR) FROM pair WHERE l_next_payment_date IS DISTINCT FROM m_next_payment_date
UNION ALL
SELECT natural_key, 'status', CAST(l_status AS VARCHAR), CAST(m_status AS VARCHAR) FROM pair WHERE l_status IS DISTINCT FROM m_status
UNION ALL
SELECT natural_key, 'delinquency_days', CAST(l_delinquency_days AS VARCHAR), CAST(m_delinquency_days AS VARCHAR) FROM pair WHERE l_delinquency_days IS DISTINCT FROM m_delinquency_days
UNION ALL
SELECT natural_key, 'escrow_balance', CAST(l_escrow_balance AS VARCHAR), CAST(m_escrow_balance AS VARCHAR) FROM pair WHERE l_escrow_balance IS DISTINCT FROM m_escrow_balance
UNION ALL
SELECT natural_key, 'ltv_percent', CAST(l_ltv_percent AS VARCHAR), CAST(m_ltv_percent AS VARCHAR) FROM pair WHERE l_ltv_percent IS DISTINCT FROM m_ltv_percent
UNION ALL
SELECT natural_key, 'property_address', CAST(l_property_address AS VARCHAR), CAST(m_property_address AS VARCHAR) FROM pair WHERE l_property_address IS DISTINCT FROM m_property_address
UNION ALL
SELECT natural_key, 'property_city', CAST(l_property_city AS VARCHAR), CAST(m_property_city AS VARCHAR) FROM pair WHERE l_property_city IS DISTINCT FROM m_property_city
UNION ALL
SELECT natural_key, 'property_state', CAST(l_property_state AS VARCHAR), CAST(m_property_state AS VARCHAR) FROM pair WHERE l_property_state IS DISTINCT FROM m_property_state
UNION ALL
SELECT natural_key, 'property_zip', CAST(l_property_zip AS VARCHAR), CAST(m_property_zip AS VARCHAR) FROM pair WHERE l_property_zip IS DISTINCT FROM m_property_zip
UNION ALL
SELECT natural_key, 'property_type', CAST(l_property_type AS VARCHAR), CAST(m_property_type AS VARCHAR) FROM pair WHERE l_property_type IS DISTINCT FROM m_property_type
UNION ALL
SELECT natural_key, 'appraised_value', CAST(l_appraised_value AS VARCHAR), CAST(m_appraised_value AS VARCHAR) FROM pair WHERE l_appraised_value IS DISTINCT FROM m_appraised_value
UNION ALL
SELECT natural_key, 'created_at', CAST(l_created_at AS VARCHAR), CAST(m_created_at AS VARCHAR) FROM pair WHERE l_created_at IS DISTINCT FROM m_created_at
UNION ALL
SELECT natural_key, 'updated_at', CAST(l_updated_at AS VARCHAR), CAST(m_updated_at AS VARCHAR) FROM pair WHERE l_updated_at IS DISTINCT FROM m_updated_at
ORDER BY 1, 2;

-- @check C3_payments_columns CHECK
-- Every payments column equals its converted CDW_PMT_HIST value. One row per differing field.
WITH pair AS (
    SELECT TRIM(l.PMT_SEQ_NBR) AS natural_key,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PMT_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_payment_date, m.payment_date AS m_payment_date,
        CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_total_amount, m.total_amount AS m_total_amount,
        CAST(REPLACE(NULLIF(TRIM(l.PMT_PRIN_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_principal_amount, m.principal_amount AS m_principal_amount,
        CAST(REPLACE(NULLIF(TRIM(l.PMT_INT_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_interest_amount, m.interest_amount AS m_interest_amount,
        CAST(REPLACE(NULLIF(TRIM(l.PMT_ESCROW_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS l_escrow_amount, m.escrow_amount AS m_escrow_amount,
        CAST(REPLACE(NULLIF(TRIM(l.PMT_LATE_FEE), ''), ',', '') AS DECIMAL(20, 6)) AS l_late_fee, m.late_fee AS m_late_fee,
        CASE NULLIF(TRIM(l.PMT_TYP_CD), '') WHEN 'REG' THEN 'REGULAR' WHEN 'EXT' THEN 'EXTRA' WHEN 'PRT' THEN 'PARTIAL' WHEN 'PRE' THEN 'PREPAYMENT' ELSE NULLIF(TRIM(l.PMT_TYP_CD), '') END AS l_type, m.type AS m_type,
        CASE NULLIF(TRIM(l.PMT_STAT_CD), '') WHEN 'PST' THEN 'POSTED' WHEN 'REV' THEN 'REVERSED' WHEN 'NSF' THEN 'NSF' WHEN 'PND' THEN 'PENDING' ELSE NULLIF(TRIM(l.PMT_STAT_CD), '') END AS l_status, m.status AS m_status,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PMT_RECV_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_received_date, m.received_date AS m_received_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PMT_PROC_DT), ''), 'MM/dd/yyyy') AS DATE) AS l_processed_date, m.processed_date AS m_processed_date,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PMT_CRET_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_created_at, m.created_at AS m_created_at,
        CAST(PARSEDATETIME(NULLIF(TRIM(l.PMT_UPDT_DT), ''), 'MM/dd/yyyy') AS TIMESTAMP) AS l_updated_at, m.updated_at AS m_updated_at
    FROM CDW_PMT_HIST l JOIN payments m ON m.external_id = TRIM(l.PMT_SEQ_NBR)
)
SELECT natural_key, 'payment_date' AS modern_column, CAST(l_payment_date AS VARCHAR) AS legacy_value, CAST(m_payment_date AS VARCHAR) AS modern_value FROM pair WHERE l_payment_date IS DISTINCT FROM m_payment_date
UNION ALL
SELECT natural_key, 'total_amount', CAST(l_total_amount AS VARCHAR), CAST(m_total_amount AS VARCHAR) FROM pair WHERE l_total_amount IS DISTINCT FROM m_total_amount
UNION ALL
SELECT natural_key, 'principal_amount', CAST(l_principal_amount AS VARCHAR), CAST(m_principal_amount AS VARCHAR) FROM pair WHERE l_principal_amount IS DISTINCT FROM m_principal_amount
UNION ALL
SELECT natural_key, 'interest_amount', CAST(l_interest_amount AS VARCHAR), CAST(m_interest_amount AS VARCHAR) FROM pair WHERE l_interest_amount IS DISTINCT FROM m_interest_amount
UNION ALL
SELECT natural_key, 'escrow_amount', CAST(l_escrow_amount AS VARCHAR), CAST(m_escrow_amount AS VARCHAR) FROM pair WHERE l_escrow_amount IS DISTINCT FROM m_escrow_amount
UNION ALL
SELECT natural_key, 'late_fee', CAST(l_late_fee AS VARCHAR), CAST(m_late_fee AS VARCHAR) FROM pair WHERE l_late_fee IS DISTINCT FROM m_late_fee
UNION ALL
SELECT natural_key, 'type', CAST(l_type AS VARCHAR), CAST(m_type AS VARCHAR) FROM pair WHERE l_type IS DISTINCT FROM m_type
UNION ALL
SELECT natural_key, 'status', CAST(l_status AS VARCHAR), CAST(m_status AS VARCHAR) FROM pair WHERE l_status IS DISTINCT FROM m_status
UNION ALL
SELECT natural_key, 'received_date', CAST(l_received_date AS VARCHAR), CAST(m_received_date AS VARCHAR) FROM pair WHERE l_received_date IS DISTINCT FROM m_received_date
UNION ALL
SELECT natural_key, 'processed_date', CAST(l_processed_date AS VARCHAR), CAST(m_processed_date AS VARCHAR) FROM pair WHERE l_processed_date IS DISTINCT FROM m_processed_date
UNION ALL
SELECT natural_key, 'created_at', CAST(l_created_at AS VARCHAR), CAST(m_created_at AS VARCHAR) FROM pair WHERE l_created_at IS DISTINCT FROM m_created_at
UNION ALL
SELECT natural_key, 'updated_at', CAST(l_updated_at AS VARCHAR), CAST(m_updated_at AS VARCHAR) FROM pair WHERE l_updated_at IS DISTINCT FROM m_updated_at
ORDER BY 1, 2;

-- @check C4_amount_totals SUMMARY
-- Sum of every money column, legacy vs modern. Expected difference 0 everywhere
-- (payments.total_amount = 17536.42 on the seed data).
WITH sums(modern_table, modern_column, legacy_sum, modern_sum) AS (
    SELECT 'borrowers', 'annual_income', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.BORR_ANN_INCM), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_BORR_MSTR l), 0), COALESCE((SELECT SUM(annual_income) FROM borrowers), 0) UNION ALL
    SELECT 'loan_products', 'min_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROD_MIN_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_PROD l), 0), COALESCE((SELECT SUM(min_amount) FROM loan_products), 0) UNION ALL
    SELECT 'loan_products', 'max_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROD_MAX_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_PROD l), 0), COALESCE((SELECT SUM(max_amount) FROM loan_products), 0) UNION ALL
    SELECT 'loan_accounts', 'original_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_ORIG_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(original_amount) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'current_balance', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_CURR_BAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(current_balance) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'monthly_payment', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_PMT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(monthly_payment) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'escrow_balance', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_ESCROW_BAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(escrow_balance) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'appraised_value', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROP_APRS_VAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(appraised_value) FROM loan_accounts), 0) UNION ALL
    SELECT 'payments', 'total_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(total_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'principal_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_PRIN_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(principal_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'interest_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_INT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(interest_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'escrow_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_ESCROW_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(escrow_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'late_fee', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_LATE_FEE), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(late_fee) FROM payments), 0)
)
SELECT modern_table, modern_column, legacy_sum, modern_sum, modern_sum - legacy_sum AS difference
FROM sums
ORDER BY modern_table, modern_column;

-- @check C4_amount_total_mismatch CHECK
-- Money columns whose legacy and modern sums differ.
WITH sums(modern_table, modern_column, legacy_sum, modern_sum) AS (
    SELECT 'borrowers', 'annual_income', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.BORR_ANN_INCM), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_BORR_MSTR l), 0), COALESCE((SELECT SUM(annual_income) FROM borrowers), 0) UNION ALL
    SELECT 'loan_products', 'min_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROD_MIN_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_PROD l), 0), COALESCE((SELECT SUM(min_amount) FROM loan_products), 0) UNION ALL
    SELECT 'loan_products', 'max_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROD_MAX_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_PROD l), 0), COALESCE((SELECT SUM(max_amount) FROM loan_products), 0) UNION ALL
    SELECT 'loan_accounts', 'original_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_ORIG_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(original_amount) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'current_balance', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_CURR_BAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(current_balance) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'monthly_payment', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_PMT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(monthly_payment) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'escrow_balance', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.LN_ESCROW_BAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(escrow_balance) FROM loan_accounts), 0) UNION ALL
    SELECT 'loan_accounts', 'appraised_value', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PROP_APRS_VAL), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_LN_ACCT l), 0), COALESCE((SELECT SUM(appraised_value) FROM loan_accounts), 0) UNION ALL
    SELECT 'payments', 'total_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(total_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'principal_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_PRIN_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(principal_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'interest_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_INT_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(interest_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'escrow_amount', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_ESCROW_AMT), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(escrow_amount) FROM payments), 0) UNION ALL
    SELECT 'payments', 'late_fee', COALESCE((SELECT SUM(CAST(REPLACE(NULLIF(TRIM(l.PMT_LATE_FEE), ''), ',', '') AS DECIMAL(20, 6))) FROM CDW_PMT_HIST l), 0), COALESCE((SELECT SUM(late_fee) FROM payments), 0)
)
SELECT modern_table, modern_column, legacy_sum, modern_sum, modern_sum - legacy_sum AS difference
FROM sums
WHERE modern_sum <> legacy_sum
ORDER BY modern_table, modern_column;

-- @check C4_payments_per_loan_mismatch CHECK
-- Payment count, total and late fees per loan. Catches payments attached to the wrong loan
-- even when table-wide totals still agree. One pass over each side, grouped together.
SELECT account_number,
       SUM(legacy_payment) AS legacy_payments, SUM(modern_payment) AS modern_payments,
       SUM(legacy_total) AS legacy_total, SUM(modern_total) AS modern_total,
       SUM(legacy_late_fee) AS legacy_late_fees, SUM(modern_late_fee) AS modern_late_fees
FROM (
    SELECT TRIM(l.LN_ACCT_NBR) AS account_number,
           1 AS legacy_payment, 0 AS modern_payment,
           COALESCE(CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)), 0) AS legacy_total,
           0 AS modern_total,
           COALESCE(CAST(REPLACE(NULLIF(TRIM(l.PMT_LATE_FEE), ''), ',', '') AS DECIMAL(20, 6)), 0) AS legacy_late_fee,
           0 AS modern_late_fee
    FROM CDW_PMT_HIST l
    UNION ALL
    SELECT a.account_number, 0, 1, 0, p.total_amount, 0, COALESCE(p.late_fee, 0)
    FROM payments p JOIN loan_accounts a ON a.id = p.loan_account_id
)
GROUP BY account_number
HAVING SUM(legacy_payment) <> SUM(modern_payment)
    OR SUM(legacy_total) <> SUM(modern_total)
    OR SUM(legacy_late_fee) <> SUM(modern_late_fee)
ORDER BY account_number;

-- @check C5_foreign_key_mismatch CHECK
-- Each modern foreign key points at the parent the legacy row names.
SELECT 'loan_accounts' AS modern_table, a.account_number AS natural_key, 'borrower_id' AS modern_column,
       TRIM(l.BORR_ID) AS legacy_parent, b.external_id AS modern_parent
FROM loan_accounts a
JOIN CDW_LN_ACCT l ON TRIM(l.LN_ACCT_NBR) = a.account_number
JOIN borrowers b ON b.id = a.borrower_id
WHERE b.external_id IS DISTINCT FROM TRIM(l.BORR_ID)
UNION ALL
SELECT 'loan_accounts', a.account_number, 'product_id', TRIM(l.PROD_CD), pr.code
FROM loan_accounts a
JOIN CDW_LN_ACCT l ON TRIM(l.LN_ACCT_NBR) = a.account_number
JOIN loan_products pr ON pr.id = a.product_id
WHERE pr.code IS DISTINCT FROM TRIM(l.PROD_CD)
UNION ALL
SELECT 'payments', p.external_id, 'loan_account_id', TRIM(l.LN_ACCT_NBR), a.account_number
FROM payments p
JOIN CDW_PMT_HIST l ON TRIM(l.PMT_SEQ_NBR) = p.external_id
JOIN loan_accounts a ON a.id = p.loan_account_id
WHERE a.account_number IS DISTINCT FROM TRIM(l.LN_ACCT_NBR)
ORDER BY 1, 2;

-- @check C6_payment_total_rules CHECK
-- Payment totals are copied as recorded: never recalculated from the components and
-- never increased by the late fee (the late fee stays in its own column).
SELECT p.external_id AS payment_id, 'total_amount recalculated from components' AS problem,
       CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)) AS legacy_total, p.total_amount AS modern_total
FROM payments p JOIN CDW_PMT_HIST l ON TRIM(l.PMT_SEQ_NBR) = p.external_id
WHERE p.total_amount <> CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6))
  AND p.total_amount = COALESCE(p.principal_amount, 0) + COALESCE(p.interest_amount, 0) + COALESCE(p.escrow_amount, 0)
UNION ALL
SELECT p.external_id, 'late fee added to total_amount', CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)), p.total_amount
FROM payments p JOIN CDW_PMT_HIST l ON TRIM(l.PMT_SEQ_NBR) = p.external_id
WHERE COALESCE(p.late_fee, 0) <> 0
  AND p.total_amount = CAST(REPLACE(NULLIF(TRIM(l.PMT_AMT), ''), ',', '') AS DECIMAL(20, 6)) + p.late_fee
ORDER BY 1;

-- @check C7_payment_components_differ INFO
-- Payments whose principal + interest + escrow differs from the recorded total.
-- Expected on the seed data: PMT-2025120001 and PMT-2025110001 (LN-2019-00142),
-- total 1487.02 vs components 1887.02. Source-data issue, kept as recorded (see C6).
SELECT a.account_number, p.external_id AS payment_id, p.total_amount,
       COALESCE(p.principal_amount, 0) + COALESCE(p.interest_amount, 0) + COALESCE(p.escrow_amount, 0) AS components_sum,
       p.total_amount - (COALESCE(p.principal_amount, 0) + COALESCE(p.interest_amount, 0) + COALESCE(p.escrow_amount, 0)) AS difference
FROM payments p JOIN loan_accounts a ON a.id = p.loan_account_id
WHERE p.total_amount <> COALESCE(p.principal_amount, 0) + COALESCE(p.interest_amount, 0) + COALESCE(p.escrow_amount, 0)
ORDER BY a.account_number, p.external_id;

-- @check C7_denormalized_name_drift INFO
-- Borrower names copied into CDW_LN_ACCT that disagree with CDW_BORR_MSTR. The migration
-- drops the copy and uses the borrower row, so any drift changes the loan's borrowerName.
SELECT TRIM(a.LN_ACCT_NBR) AS account_number, TRIM(a.BORR_ID) AS borrower_id,
       a.BORR_FST_NM AS loan_first_name, a.BORR_LST_NM AS loan_last_name,
       b.BORR_FST_NM AS borrower_first_name, b.BORR_LST_NM AS borrower_last_name
FROM CDW_LN_ACCT a JOIN CDW_BORR_MSTR b ON TRIM(b.BORR_ID) = TRIM(a.BORR_ID)
WHERE TRIM(a.BORR_FST_NM) IS DISTINCT FROM TRIM(b.BORR_FST_NM)
   OR TRIM(a.BORR_LST_NM) IS DISTINCT FROM TRIM(b.BORR_LST_NM)
ORDER BY 1;

-- @check C7_legacy_values_migration_would_reject INFO
-- Legacy values the migration rejects (the whole row is skipped and reported):
-- missing required values, unparseable amounts/numbers/dates, unknown PROD_STAT_CD,
-- and child rows whose parent does not exist. Expected on the seed data: no rows.
-- Date checks are format-only: impossible dates such as 02/30/1980 are caught by the
-- migration's strict parser and then show up in C2 as missing in modern.
SELECT 'CDW_BORR_MSTR' AS legacy_table, TRIM(BORR_ID) AS legacy_key, 'BORR_ID' AS legacy_column, BORR_ID AS legacy_value, 'required value is missing' AS reason FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_ID), '') IS NULL
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_FST_NM', BORR_FST_NM, 'required value is missing' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_FST_NM), '') IS NULL
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_LST_NM', BORR_LST_NM, 'required value is missing' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_LST_NM), '') IS NULL
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_DOB_DT', BORR_DOB_DT, 'not a MM/DD/YYYY date' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_DOB_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(BORR_DOB_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_CRDT_SCR', BORR_CRDT_SCR, 'not a valid integer' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_CRDT_SCR), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(BORR_CRDT_SCR), '^-?\d+$')
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_ANN_INCM', BORR_ANN_INCM, 'not a valid amount' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_ANN_INCM), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(BORR_ANN_INCM), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_CRET_DT', BORR_CRET_DT, 'not a MM/DD/YYYY date' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_CRET_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(BORR_CRET_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_BORR_MSTR', TRIM(BORR_ID), 'BORR_UPDT_DT', BORR_UPDT_DT, 'not a MM/DD/YYYY date' FROM CDW_BORR_MSTR WHERE NULLIF(TRIM(BORR_UPDT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(BORR_UPDT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_CD', PROD_CD, 'required value is missing' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_CD), '') IS NULL
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_DESC_TXT', PROD_DESC_TXT, 'required value is missing' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_DESC_TXT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_TYP_CD', PROD_TYP_CD, 'required value is missing' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_TYP_CD), '') IS NULL
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_TERM_MOS', PROD_TERM_MOS, 'required value is missing' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_TERM_MOS), '') IS NULL
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_RT_TYP', PROD_RT_TYP, 'required value is missing' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_RT_TYP), '') IS NULL
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_TERM_MOS', PROD_TERM_MOS, 'not a valid integer' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_TERM_MOS), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROD_TERM_MOS), '^-?\d+$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_MIN_AMT', PROD_MIN_AMT, 'not a valid amount' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_MIN_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROD_MIN_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_MAX_AMT', PROD_MAX_AMT, 'not a valid amount' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_MAX_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROD_MAX_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_EFF_DT', PROD_EFF_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_EFF_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROD_EFF_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_EXP_DT', PROD_EXP_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_EXP_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROD_EXP_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ACCT_NBR', LN_ACCT_NBR, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ACCT_NBR), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'BORR_ID', BORR_ID, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(BORR_ID), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'PROD_CD', PROD_CD, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(PROD_CD), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ORIG_AMT', LN_ORIG_AMT, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ORIG_AMT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_CURR_BAL', LN_CURR_BAL, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_CURR_BAL), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_INT_RT', LN_INT_RT, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_INT_RT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_TERM_MOS', LN_TERM_MOS, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_TERM_MOS), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_PMT_AMT', LN_PMT_AMT, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_PMT_AMT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ORIG_DT', LN_ORIG_DT, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ORIG_DT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_MAT_DT', LN_MAT_DT, 'required value is missing' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_MAT_DT), '') IS NULL
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ORIG_AMT', LN_ORIG_AMT, 'not a valid amount' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ORIG_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_ORIG_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_CURR_BAL', LN_CURR_BAL, 'not a valid amount' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_CURR_BAL), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_CURR_BAL), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_INT_RT', LN_INT_RT, 'not a valid decimal' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_INT_RT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_INT_RT), '^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_TERM_MOS', LN_TERM_MOS, 'not a valid integer' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_TERM_MOS), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_TERM_MOS), '^-?\d+$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_PMT_AMT', LN_PMT_AMT, 'not a valid amount' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_PMT_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_PMT_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ORIG_DT', LN_ORIG_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ORIG_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_ORIG_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_MAT_DT', LN_MAT_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_MAT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_MAT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_1ST_PMT_DT', LN_1ST_PMT_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_1ST_PMT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_1ST_PMT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_NXT_PMT_DT', LN_NXT_PMT_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_NXT_PMT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_NXT_PMT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_DLQ_DAYS', LN_DLQ_DAYS, 'not a valid integer' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_DLQ_DAYS), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_DLQ_DAYS), '^-?\d+$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_ESCROW_BAL', LN_ESCROW_BAL, 'not a valid amount' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_ESCROW_BAL), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_ESCROW_BAL), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_LTV_PCT', LN_LTV_PCT, 'not a valid decimal' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_LTV_PCT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_LTV_PCT), '^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'PROP_APRS_VAL', PROP_APRS_VAL, 'not a valid amount' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(PROP_APRS_VAL), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PROP_APRS_VAL), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_CRET_DT', LN_CRET_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_CRET_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_CRET_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(LN_ACCT_NBR), 'LN_UPDT_DT', LN_UPDT_DT, 'not a MM/DD/YYYY date' FROM CDW_LN_ACCT WHERE NULLIF(TRIM(LN_UPDT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(LN_UPDT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_SEQ_NBR', PMT_SEQ_NBR, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_SEQ_NBR), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'LN_ACCT_NBR', LN_ACCT_NBR, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(LN_ACCT_NBR), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_DT', PMT_DT, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_DT), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_AMT', PMT_AMT, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_AMT), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_TYP_CD', PMT_TYP_CD, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_TYP_CD), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_STAT_CD', PMT_STAT_CD, 'required value is missing' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_STAT_CD), '') IS NULL
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_DT', PMT_DT, 'not a MM/DD/YYYY date' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_AMT', PMT_AMT, 'not a valid amount' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_PRIN_AMT', PMT_PRIN_AMT, 'not a valid amount' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_PRIN_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_PRIN_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_INT_AMT', PMT_INT_AMT, 'not a valid amount' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_INT_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_INT_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_ESCROW_AMT', PMT_ESCROW_AMT, 'not a valid amount' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_ESCROW_AMT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_ESCROW_AMT), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_LATE_FEE', PMT_LATE_FEE, 'not a valid amount' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_LATE_FEE), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_LATE_FEE), '^-?\d{1,3}(,\d{3})*(\.\d+)?$|^-?\d+(\.\d+)?$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_RECV_DT', PMT_RECV_DT, 'not a MM/DD/YYYY date' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_RECV_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_RECV_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_PROC_DT', PMT_PROC_DT, 'not a MM/DD/YYYY date' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_PROC_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_PROC_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_CRET_DT', PMT_CRET_DT, 'not a MM/DD/YYYY date' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_CRET_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_CRET_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(PMT_SEQ_NBR), 'PMT_UPDT_DT', PMT_UPDT_DT, 'not a MM/DD/YYYY date' FROM CDW_PMT_HIST WHERE NULLIF(TRIM(PMT_UPDT_DT), '') IS NOT NULL AND NOT REGEXP_LIKE(TRIM(PMT_UPDT_DT), '^\d{2}/\d{2}/\d{4}$')
UNION ALL
SELECT 'CDW_LN_PROD', TRIM(PROD_CD), 'PROD_STAT_CD', PROD_STAT_CD, 'expected ACT or INA' FROM CDW_LN_PROD WHERE NULLIF(TRIM(PROD_STAT_CD), '') IS NOT NULL AND TRIM(PROD_STAT_CD) NOT IN ('ACT', 'INA')
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(a.LN_ACCT_NBR), 'BORR_ID', a.BORR_ID, 'no such borrower in CDW_BORR_MSTR' FROM CDW_LN_ACCT a WHERE NULLIF(TRIM(a.BORR_ID), '') IS NOT NULL AND TRIM(a.BORR_ID) NOT IN (SELECT TRIM(b.BORR_ID) FROM CDW_BORR_MSTR b WHERE b.BORR_ID IS NOT NULL)
UNION ALL
SELECT 'CDW_LN_ACCT', TRIM(a.LN_ACCT_NBR), 'PROD_CD', a.PROD_CD, 'no such product in CDW_LN_PROD' FROM CDW_LN_ACCT a WHERE NULLIF(TRIM(a.PROD_CD), '') IS NOT NULL AND TRIM(a.PROD_CD) NOT IN (SELECT TRIM(p.PROD_CD) FROM CDW_LN_PROD p WHERE p.PROD_CD IS NOT NULL)
UNION ALL
SELECT 'CDW_PMT_HIST', TRIM(p.PMT_SEQ_NBR), 'LN_ACCT_NBR', p.LN_ACCT_NBR, 'no such loan in CDW_LN_ACCT' FROM CDW_PMT_HIST p WHERE NULLIF(TRIM(p.LN_ACCT_NBR), '') IS NOT NULL AND TRIM(p.LN_ACCT_NBR) NOT IN (SELECT TRIM(a.LN_ACCT_NBR) FROM CDW_LN_ACCT a WHERE a.LN_ACCT_NBR IS NOT NULL)
ORDER BY 1, 2, 3;
