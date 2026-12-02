-- =============================================================================
-- MODERN SCHEMA (Target State), Flyway V1. Never edit: add a new version instead.
-- =============================================================================
-- This is the target schema that the application should be migrated to.
-- Key improvements over legacy:
--   1. Proper data types (DATE, DECIMAL, INTEGER, BOOLEAN)
--   2. Clear, readable column names
--   3. Normalized structure (no duplicated borrower data in loans)
--   4. Foreign key constraints for referential integrity
--   5. Proper indexing
--   6. Timestamps instead of string dates
--   7. Enum-like status fields with CHECK constraints
--
-- Approved changes (docs/architecture/00_MIGRATION_PROPOSAL.md, section 9C):
--   DV1: payments.payment_id keeps the legacy PMT_SEQ_NBR.
--   DV5: CHECK constraints on the 5 columns with a closed value list.
-- Applied by Flyway as src/main/resources/db/migration/V1__create_modern_tables.sql.
-- =============================================================================

CREATE TABLE borrowers (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    external_id     VARCHAR(20) UNIQUE NOT NULL,
    first_name      VARCHAR(50) NOT NULL,
    last_name       VARCHAR(50) NOT NULL,
    middle_initial  VARCHAR(1),
    ssn_hash        VARCHAR(100),
    date_of_birth   DATE,
    address_line1   VARCHAR(100),
    address_line2   VARCHAR(100),
    city            VARCHAR(50),
    state           VARCHAR(2),
    zip_code        VARCHAR(10),
    phone           VARCHAR(15),
    email           VARCHAR(100),
    credit_score    INTEGER,
    employment_status VARCHAR(20),
    annual_income   DECIMAL(12, 2),
    status          VARCHAR(10) DEFAULT 'ACTIVE',
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_borrowers_status CHECK (status IN ('ACTIVE', 'INACTIVE'))                    -- DV5
);

CREATE TABLE loan_products (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    code            VARCHAR(10) UNIQUE NOT NULL,
    name            VARCHAR(200) NOT NULL,
    type            VARCHAR(5) NOT NULL,          -- FXD, ARM, FHA, VA
    term_months     INTEGER NOT NULL,
    rate_type       VARCHAR(10) NOT NULL,          -- FIXED, VARIABLE
    min_amount      DECIMAL(12, 2),
    max_amount      DECIMAL(12, 2),
    is_active       BOOLEAN DEFAULT TRUE,
    effective_date  DATE,
    expiration_date DATE,

    CONSTRAINT ck_loan_products_rate_type CHECK (rate_type IN ('FIXED', 'VARIABLE'))          -- DV5
);

CREATE TABLE loan_accounts (
    id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
    account_number      VARCHAR(20) UNIQUE NOT NULL,
    borrower_id         BIGINT NOT NULL,
    product_id          BIGINT NOT NULL,
    original_amount     DECIMAL(12, 2) NOT NULL,
    current_balance     DECIMAL(12, 2) NOT NULL,
    interest_rate       DECIMAL(5, 3) NOT NULL,
    term_months         INTEGER NOT NULL,
    monthly_payment     DECIMAL(10, 2) NOT NULL,
    origination_date    DATE NOT NULL,
    maturity_date       DATE NOT NULL,
    first_payment_date  DATE,
    next_payment_date   DATE,
    status              VARCHAR(15) DEFAULT 'ACTIVE',
    delinquency_days    INTEGER DEFAULT 0,
    escrow_balance      DECIMAL(10, 2) DEFAULT 0,
    ltv_percent         DECIMAL(5, 2),
    property_address    VARCHAR(100),
    property_city       VARCHAR(50),
    property_state      VARCHAR(2),
    property_zip        VARCHAR(10),
    property_type       VARCHAR(30),
    appraised_value     DECIMAL(12, 2),
    created_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    FOREIGN KEY (borrower_id) REFERENCES borrowers(id),
    FOREIGN KEY (product_id) REFERENCES loan_products(id),
    CONSTRAINT ck_loan_accounts_status CHECK (status IN ('ACTIVE', 'CLOSED', 'DEFAULT', 'FORBEARANCE'))  -- DV5
);

CREATE TABLE payments (
    id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
    loan_account_id     BIGINT NOT NULL,
    payment_id          VARCHAR(20) UNIQUE NOT NULL,   -- DV1: legacy PMT_SEQ_NBR, returned as paymentId
    payment_date        DATE NOT NULL,
    total_amount        DECIMAL(10, 2) NOT NULL,
    principal_amount    DECIMAL(10, 2),
    interest_amount     DECIMAL(10, 2),
    escrow_amount       DECIMAL(10, 2),
    late_fee            DECIMAL(10, 2) DEFAULT 0,
    type                VARCHAR(15) NOT NULL,      -- REGULAR, EXTRA, PARTIAL, PREPAYMENT
    status              VARCHAR(15) NOT NULL,      -- POSTED, REVERSED, NSF, PENDING
    received_date       DATE,
    processed_date      DATE,
    created_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    FOREIGN KEY (loan_account_id) REFERENCES loan_accounts(id),
    CONSTRAINT ck_payments_type CHECK (type IN ('REGULAR', 'EXTRA', 'PARTIAL', 'PREPAYMENT')),   -- DV5
    CONSTRAINT ck_payments_status CHECK (status IN ('POSTED', 'REVERSED', 'NSF', 'PENDING'))     -- DV5
);

-- Indexes for common queries
CREATE INDEX idx_borrowers_email ON borrowers(email);
CREATE INDEX idx_borrowers_status ON borrowers(status);
CREATE INDEX idx_loan_accounts_borrower ON loan_accounts(borrower_id);
CREATE INDEX idx_loan_accounts_status ON loan_accounts(status);
CREATE INDEX idx_payments_loan ON payments(loan_account_id);
CREATE INDEX idx_payments_date ON payments(payment_date);
