--liquibase formatted sql

--changeset unitmesh:001-currencies
CREATE TABLE currencies (
    id CHAR(36) NOT NULL,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    symbol VARCHAR(16) NOT NULL,
    decimal_places INT NOT NULL,
    currency_type VARCHAR(16) NOT NULL,
    owner_user_id CHAR(36) NULL,
    is_base_currency BOOLEAN NOT NULL DEFAULT FALSE,
    max_supply DECIMAL(38, 18) NULL,
    transfers_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_currencies_code UNIQUE (code),
    CONSTRAINT chk_currencies_decimal_places CHECK (decimal_places BETWEEN 0 AND 18),
    CONSTRAINT chk_currencies_type CHECK (currency_type IN ('SYSTEM', 'CUSTOM')),
    CONSTRAINT chk_currencies_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT chk_currencies_max_supply CHECK (max_supply IS NULL OR max_supply > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_currencies_type_status ON currencies (currency_type, status);
CREATE INDEX idx_currencies_owner ON currencies (owner_user_id);

--changeset unitmesh:002-currency-rate-versions
CREATE TABLE currency_rate_versions (
    id CHAR(36) NOT NULL,
    currency_id CHAR(36) NOT NULL,
    version_number INT NOT NULL,
    rate_to_base DECIMAL(38, 18) NOT NULL,
    effective_from TIMESTAMP(6) NOT NULL,
    effective_until TIMESTAMP(6) NULL,
    created_by CHAR(36) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_crv_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT uq_crv_currency_version UNIQUE (currency_id, version_number),
    CONSTRAINT chk_crv_rate_positive CHECK (rate_to_base > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_crv_currency_effective ON currency_rate_versions (currency_id, effective_from, effective_until);

--changeset unitmesh:003-currency-exchange-rates
CREATE TABLE currency_exchange_rates (
    id CHAR(36) NOT NULL,
    source_currency_id CHAR(36) NOT NULL,
    target_currency_id CHAR(36) NOT NULL,
    rate DECIMAL(38, 18) NOT NULL,
    rate_version INT NOT NULL,
    effective_from TIMESTAMP(6) NOT NULL,
    effective_until TIMESTAMP(6) NULL,
    created_by CHAR(36) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_cer_source FOREIGN KEY (source_currency_id) REFERENCES currencies (id),
    CONSTRAINT fk_cer_target FOREIGN KEY (target_currency_id) REFERENCES currencies (id),
    CONSTRAINT uq_cer_pair_version UNIQUE (source_currency_id, target_currency_id, rate_version),
    CONSTRAINT chk_cer_rate_positive CHECK (rate > 0),
    CONSTRAINT chk_cer_diff_currencies CHECK (source_currency_id <> target_currency_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_cer_pair_effective ON currency_exchange_rates (source_currency_id, target_currency_id, effective_from, effective_until);

--changeset unitmesh:004-accounts
CREATE TABLE accounts (
    id CHAR(36) NOT NULL,
    account_number VARCHAR(16) NOT NULL,
    owner_user_id CHAR(36) NOT NULL,
    project_id CHAR(36) NULL,
    currency_id CHAR(36) NOT NULL,
    account_type VARCHAR(16) NOT NULL,
    account_name VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_accounts_number UNIQUE (account_number),
    CONSTRAINT fk_accounts_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT chk_accounts_type CHECK (account_type IN ('PERSONAL', 'APPLICATION')),
    CONSTRAINT chk_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_accounts_owner ON accounts (owner_user_id, status);
CREATE INDEX idx_accounts_project ON accounts (project_id);
CREATE INDEX idx_accounts_currency ON accounts (currency_id);

--changeset unitmesh:005-account-balances
CREATE TABLE account_balances (
    account_id CHAR(36) NOT NULL,
    available_balance DECIMAL(38, 18) NOT NULL DEFAULT 0.000000000000000000,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (account_id),
    CONSTRAINT fk_ab_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT chk_ab_non_negative CHECK (available_balance >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--changeset unitmesh:006-ledger-accounts
CREATE TABLE ledger_accounts (
    id CHAR(36) NOT NULL,
    account_id CHAR(36) NULL,
    system_account_type VARCHAR(32) NULL,
    currency_id CHAR(36) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_la_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_la_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT uq_la_account UNIQUE (account_id),
    CONSTRAINT uq_la_system_currency UNIQUE (system_account_type, currency_id),
    CONSTRAINT chk_la_system_type CHECK (system_account_type IS NULL OR system_account_type IN ('ISSUANCE', 'FX_POSITION', 'ADJUSTMENT')),
    CONSTRAINT chk_la_exclusive CHECK ((account_id IS NOT NULL AND system_account_type IS NULL) OR (account_id IS NULL AND system_account_type IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_la_currency ON ledger_accounts (currency_id);

--changeset unitmesh:007-ledger-transactions
CREATE TABLE ledger_transactions (
    id CHAR(36) NOT NULL,
    reference VARCHAR(64) NOT NULL,
    transaction_type VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL,
    initiator_user_id CHAR(36) NULL,
    initiator_project_id CHAR(36) NULL,
    currency_id CHAR(36) NOT NULL,
    idempotency_key VARCHAR(128) NULL,
    description VARCHAR(512) NULL,
    metadata JSON NULL,
    original_transaction_id CHAR(36) NULL,
    source_currency_id CHAR(36) NULL,
    target_currency_id CHAR(36) NULL,
    source_amount DECIMAL(38, 18) NULL,
    target_amount DECIMAL(38, 18) NULL,
    exchange_rate DECIMAL(38, 18) NULL,
    rate_version INT NULL,
    rounding_method VARCHAR(32) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    posted_at TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_lt_reference UNIQUE (reference),
    CONSTRAINT fk_lt_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT fk_lt_original FOREIGN KEY (original_transaction_id) REFERENCES ledger_transactions (id),
    CONSTRAINT fk_lt_source_currency FOREIGN KEY (source_currency_id) REFERENCES currencies (id),
    CONSTRAINT fk_lt_target_currency FOREIGN KEY (target_currency_id) REFERENCES currencies (id),
    CONSTRAINT chk_lt_type CHECK (transaction_type IN ('MINT', 'TRANSFER', 'CURRENCY_CONVERSION', 'BURN', 'REVERSAL', 'ADJUSTMENT')),
    CONSTRAINT chk_lt_status CHECK (status IN ('PENDING', 'POSTED', 'FAILED', 'REVERSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_lt_initiator_created ON ledger_transactions (initiator_user_id, created_at);
CREATE INDEX idx_lt_currency_type_created ON ledger_transactions (currency_id, transaction_type, created_at);
CREATE INDEX idx_lt_original ON ledger_transactions (original_transaction_id);
CREATE INDEX idx_lt_created ON ledger_transactions (created_at);

--changeset unitmesh:008-ledger-entries
CREATE TABLE ledger_entries (
    id CHAR(36) NOT NULL,
    transaction_id CHAR(36) NOT NULL,
    ledger_account_id CHAR(36) NOT NULL,
    currency_id CHAR(36) NOT NULL,
    entry_type VARCHAR(16) NOT NULL,
    amount DECIMAL(38, 18) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_le_transaction FOREIGN KEY (transaction_id) REFERENCES ledger_transactions (id),
    CONSTRAINT fk_le_ledger_account FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT fk_le_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT chk_le_entry_type CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_le_amount_positive CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_le_account_created ON ledger_entries (ledger_account_id, created_at);
CREATE INDEX idx_le_transaction ON ledger_entries (transaction_id);

--changeset unitmesh:009-idempotency-records
CREATE TABLE idempotency_records (
    id CHAR(36) NOT NULL,
    principal_type VARCHAR(16) NOT NULL,
    principal_id CHAR(36) NOT NULL,
    endpoint VARCHAR(128) NOT NULL,
    idem_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    response_status INT NOT NULL,
    response_body JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_idempotency_scope UNIQUE (principal_type, principal_id, endpoint, idem_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_idempotency_expires ON idempotency_records (expires_at);

--changeset unitmesh:010-minting-policies
CREATE TABLE minting_policies (
    id CHAR(36) NOT NULL,
    currency_id CHAR(36) NULL,
    user_id CHAR(36) NULL,
    scope VARCHAR(16) NOT NULL,
    limit_type VARCHAR(32) NOT NULL,
    limit_amount DECIMAL(38, 18) NULL,
    window_seconds BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_mp_currency FOREIGN KEY (currency_id) REFERENCES currencies (id),
    CONSTRAINT chk_mp_scope CHECK (scope IN ('PLATFORM', 'CURRENCY', 'USER')),
    CONSTRAINT chk_mp_limit_type CHECK (limit_type IN ('UNLIMITED', 'PER_TRANSACTION', 'DAILY', 'MONTHLY', 'PER_USER', 'PER_CURRENCY')),
    CONSTRAINT chk_mp_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT chk_mp_limit_amount CHECK (limit_type = 'UNLIMITED' OR (limit_amount IS NOT NULL AND limit_amount > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_mp_scope_status ON minting_policies (scope, status);
CREATE INDEX idx_mp_currency_status ON minting_policies (currency_id, status);
CREATE INDEX idx_mp_user_status ON minting_policies (user_id, status);

--changeset unitmesh:011-payment-audit-logs
CREATE TABLE payment_audit_logs (
    id CHAR(36) NOT NULL,
    actor_type VARCHAR(32) NOT NULL,
    actor_id CHAR(36) NULL,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NOT NULL,
    target_id VARCHAR(128) NULL,
    ip_address VARCHAR(64) NULL,
    user_agent VARCHAR(512) NULL,
    metadata JSON NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_pal_actor_created ON payment_audit_logs (actor_id, created_at);
CREATE INDEX idx_pal_action_created ON payment_audit_logs (action, created_at);
CREATE INDEX idx_pal_created ON payment_audit_logs (created_at);

--changeset unitmesh:012-payment-outbox-events
CREATE TABLE payment_outbox_events (
    id CHAR(36) NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id CHAR(36) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload JSON NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    available_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    delivered_at TIMESTAMP(6) NULL,
    last_error TEXT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT chk_poe_status CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_poe_status_available ON payment_outbox_events (status, available_at);

--changeset unitmesh:013-consumed-integration-events
CREATE TABLE consumed_integration_events (
    event_id CHAR(36) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    producer VARCHAR(64) NOT NULL,
    consumed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

--changeset unitmesh:014-user-status-cache
CREATE TABLE user_status_cache (
    user_id CHAR(36) NOT NULL,
    username VARCHAR(64) NOT NULL,
    display_name VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_usc_username ON user_status_cache (username);
