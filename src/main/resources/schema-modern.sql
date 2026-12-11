-- =============================================================================
-- MODERN SCHEMA (runtime DDL for the "modern" datasource)
-- =============================================================================
-- Based on data/modern-schema/modern_tables.sql with hardening:
--   * payments.external_ref preserves legacy CDW_PMT_HIST.PMT_SEQ_NBR
--   * CHECK constraints on status/type columns
--   * composite index payments(loan_account_id, payment_date)
--   * audit tables loan_account_status_history / payment_status_history
--   * migration_errors (quarantine) and migration_report (reconciliation)
-- Status/type values are stored as canonical upper-case codes; display strings
-- ("Active", "Single Family Residence", ...) are produced by the application.
-- =============================================================================

CREATE TABLE IF NOT EXISTS borrowers (
    id                BIGINT PRIMARY KEY AUTO_INCREMENT,
    external_id       VARCHAR(20) NOT NULL,
    first_name        VARCHAR(50) NOT NULL,
    last_name         VARCHAR(50) NOT NULL,
    middle_initial    VARCHAR(1),
    ssn_hash          VARCHAR(100),
    date_of_birth     DATE,
    address_line1     VARCHAR(100),
    address_line2     VARCHAR(100),
    city              VARCHAR(50),
    state             VARCHAR(2),
    zip_code          VARCHAR(10),
    phone             VARCHAR(15),
    email             VARCHAR(100),
    credit_score      INTEGER,
    employment_status VARCHAR(20),
    annual_income     DECIMAL(12, 2),
    status            VARCHAR(10) DEFAULT 'ACTIVE',
    created_at        TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_borrowers_external_id UNIQUE (external_id),
    CONSTRAINT ck_borrowers_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE TABLE IF NOT EXISTS loan_products (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    code            VARCHAR(10) NOT NULL,
    name            VARCHAR(200) NOT NULL,
    type            VARCHAR(5) NOT NULL,
    term_months     INTEGER NOT NULL,
    rate_type       VARCHAR(10) NOT NULL,
    min_amount      DECIMAL(12, 2),
    max_amount      DECIMAL(12, 2),
    is_active       BOOLEAN DEFAULT TRUE,
    effective_date  DATE,
    expiration_date DATE,
    CONSTRAINT uq_loan_products_code UNIQUE (code),
    CONSTRAINT ck_loan_products_type CHECK (type IN ('FXD', 'ARM', 'FHA', 'VA')),
    CONSTRAINT ck_loan_products_rate_type CHECK (rate_type IN ('FIXED', 'VARIABLE'))
);

CREATE TABLE IF NOT EXISTS loan_accounts (
    id                 BIGINT PRIMARY KEY AUTO_INCREMENT,
    account_number     VARCHAR(20) NOT NULL,
    borrower_id        BIGINT NOT NULL,
    product_id         BIGINT NOT NULL,
    original_amount    DECIMAL(12, 2) NOT NULL,
    current_balance    DECIMAL(12, 2) NOT NULL,
    interest_rate      DECIMAL(5, 3) NOT NULL,
    term_months        INTEGER NOT NULL,
    monthly_payment    DECIMAL(10, 2) NOT NULL,
    origination_date   DATE NOT NULL,
    maturity_date      DATE NOT NULL,
    first_payment_date DATE,
    next_payment_date  DATE,
    status             VARCHAR(15) DEFAULT 'ACTIVE',
    delinquency_days   INTEGER DEFAULT 0,
    escrow_balance     DECIMAL(10, 2) DEFAULT 0,
    ltv_percent        DECIMAL(5, 2),
    property_address   VARCHAR(100),
    property_city      VARCHAR(50),
    property_state     VARCHAR(2),
    property_zip       VARCHAR(10),
    property_type      VARCHAR(30),
    appraised_value    DECIMAL(12, 2),
    created_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_loan_accounts_account_number UNIQUE (account_number),
    CONSTRAINT fk_loan_accounts_borrower FOREIGN KEY (borrower_id) REFERENCES borrowers(id),
    CONSTRAINT fk_loan_accounts_product FOREIGN KEY (product_id) REFERENCES loan_products(id),
    CONSTRAINT ck_loan_accounts_status CHECK (status IN ('ACTIVE', 'CLOSED', 'DEFAULT', 'FORBEARANCE')),
    CONSTRAINT ck_loan_accounts_property_type
        CHECK (property_type IN ('SINGLE_FAMILY', 'CONDOMINIUM', 'MULTI_FAMILY', 'TOWNHOUSE'))
);

CREATE TABLE IF NOT EXISTS payments (
    id               BIGINT PRIMARY KEY AUTO_INCREMENT,
    external_ref     VARCHAR(20),
    loan_account_id  BIGINT NOT NULL,
    payment_date     DATE NOT NULL,
    total_amount     DECIMAL(10, 2) NOT NULL,
    principal_amount DECIMAL(10, 2),
    interest_amount  DECIMAL(10, 2),
    escrow_amount    DECIMAL(10, 2),
    late_fee         DECIMAL(10, 2) DEFAULT 0,
    type             VARCHAR(15) NOT NULL,
    status           VARCHAR(15) NOT NULL,
    received_date    DATE,
    processed_date   DATE,
    created_at       TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payments_external_ref UNIQUE (external_ref),
    CONSTRAINT fk_payments_loan_account FOREIGN KEY (loan_account_id) REFERENCES loan_accounts(id),
    CONSTRAINT ck_payments_type CHECK (type IN ('REGULAR', 'EXTRA', 'PARTIAL', 'PREPAYMENT')),
    CONSTRAINT ck_payments_status CHECK (status IN ('POSTED', 'REVERSED', 'NSF', 'PENDING'))
);

-- Audit / history ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS loan_account_status_history (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    loan_account_id BIGINT NOT NULL,
    old_status      VARCHAR(15),
    new_status      VARCHAR(15),
    event_type      VARCHAR(20) NOT NULL,
    changed_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_loan_status_history_account FOREIGN KEY (loan_account_id) REFERENCES loan_accounts(id),
    CONSTRAINT ck_loan_status_history_event CHECK (event_type IN ('MIGRATED', 'STATUS_CHANGE'))
);

CREATE TABLE IF NOT EXISTS payment_status_history (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    old_status VARCHAR(15),
    new_status VARCHAR(15),
    event_type VARCHAR(20) NOT NULL,
    changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payment_status_history_payment FOREIGN KEY (payment_id) REFERENCES payments(id),
    CONSTRAINT ck_payment_status_history_event CHECK (event_type IN ('MIGRATED', 'STATUS_CHANGE'))
);

-- Migration bookkeeping --------------------------------------------------------

CREATE TABLE IF NOT EXISTS migration_errors (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id        VARCHAR(36) NOT NULL,
    source_table  VARCHAR(30) NOT NULL,
    source_key    VARCHAR(50) NOT NULL,
    field_name    VARCHAR(50),
    raw_value     VARCHAR(255),
    error_message VARCHAR(500) NOT NULL,
    severity      VARCHAR(10) NOT NULL,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_migration_errors_severity CHECK (severity IN ('ERROR', 'WARNING'))
);

CREATE TABLE IF NOT EXISTS migration_report (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id       VARCHAR(36) NOT NULL,
    check_name   VARCHAR(50) NOT NULL,
    entity_name  VARCHAR(50) NOT NULL,
    legacy_value VARCHAR(100),
    modern_value VARCHAR(100),
    passed       BOOLEAN NOT NULL,
    details      VARCHAR(1000),
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Indexes ------------------------------------------------------------------------

CREATE INDEX IF NOT EXISTS idx_borrowers_email ON borrowers(email);
CREATE INDEX IF NOT EXISTS idx_borrowers_status ON borrowers(status);
CREATE INDEX IF NOT EXISTS idx_loan_accounts_borrower ON loan_accounts(borrower_id);
CREATE INDEX IF NOT EXISTS idx_loan_accounts_product ON loan_accounts(product_id);
CREATE INDEX IF NOT EXISTS idx_loan_accounts_status ON loan_accounts(status);
CREATE INDEX IF NOT EXISTS idx_payments_loan ON payments(loan_account_id);
CREATE INDEX IF NOT EXISTS idx_payments_date ON payments(payment_date);
CREATE INDEX IF NOT EXISTS idx_payments_loan_date ON payments(loan_account_id, payment_date);
CREATE INDEX IF NOT EXISTS idx_loan_status_history_account ON loan_account_status_history(loan_account_id);
CREATE INDEX IF NOT EXISTS idx_payment_status_history_payment ON payment_status_history(payment_id);
CREATE INDEX IF NOT EXISTS idx_migration_errors_run ON migration_errors(run_id);
CREATE INDEX IF NOT EXISTS idx_migration_report_run ON migration_report(run_id);
