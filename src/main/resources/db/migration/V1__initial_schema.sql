CREATE TABLE app_users (
 id UUID PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE, password_hash VARCHAR(100) NOT NULL,
 full_name VARCHAR(120) NOT NULL, role VARCHAR(20) NOT NULL CHECK (role IN ('CUSTOMER','OPERATIONS','ADMIN')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE accounts (
 id UUID PRIMARY KEY, account_number VARCHAR(24) NOT NULL UNIQUE, owner_id UUID NOT NULL REFERENCES app_users(id),
 account_type VARCHAR(20) NOT NULL CHECK (account_type IN ('SAVINGS','CURRENT')),
 status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
 currency VARCHAR(3) NOT NULL CHECK(currency='INR'), balance NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK(balance>=0),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_accounts_owner ON accounts(owner_id);
CREATE TABLE financial_transactions (
 id UUID PRIMARY KEY, type VARCHAR(20) NOT NULL CHECK(type IN ('DEPOSIT','WITHDRAWAL','TRANSFER')),
 status VARCHAR(20) NOT NULL CHECK(status IN ('POSTED')), amount NUMERIC(19,2) NOT NULL CHECK(amount>0), currency VARCHAR(3) NOT NULL,
 source_account_id UUID REFERENCES accounts(id), destination_account_id UUID REFERENCES accounts(id),
 created_by UUID NOT NULL REFERENCES app_users(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK(source_account_id IS NULL OR destination_account_id IS NULL OR source_account_id<>destination_account_id)
);
CREATE INDEX idx_tx_source ON financial_transactions(source_account_id,created_at DESC);
CREATE INDEX idx_tx_destination ON financial_transactions(destination_account_id,created_at DESC);
CREATE TABLE ledger_entries (
 id UUID PRIMARY KEY, transaction_id UUID NOT NULL REFERENCES financial_transactions(id), account_ref VARCHAR(40) NOT NULL,
 entry_type VARCHAR(10) NOT NULL CHECK(entry_type IN ('DEBIT','CREDIT')), amount NUMERIC(19,2) NOT NULL CHECK(amount>0),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_ledger_transaction ON ledger_entries(transaction_id);
CREATE TABLE idempotency_records (
 id UUID PRIMARY KEY, idempotency_key VARCHAR(120) NOT NULL UNIQUE, request_hash VARCHAR(64) NOT NULL,
 transaction_id UUID NOT NULL REFERENCES financial_transactions(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE reconciliation_batches (
 id UUID PRIMARY KEY, uploaded_by UUID NOT NULL REFERENCES app_users(id), status VARCHAR(20) NOT NULL,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), original_filename VARCHAR(255) NOT NULL
);
CREATE TABLE external_transactions (
 id UUID PRIMARY KEY, batch_id UUID NOT NULL REFERENCES reconciliation_batches(id), external_reference VARCHAR(120) NOT NULL,
 transaction_date DATE NOT NULL, amount NUMERIC(19,2) NOT NULL, type VARCHAR(20) NOT NULL, description VARCHAR(500), row_number INT NOT NULL
);
CREATE INDEX idx_external_ref ON external_transactions(external_reference);
CREATE TABLE reconciliation_results (
 id UUID PRIMARY KEY, batch_id UUID NOT NULL REFERENCES reconciliation_batches(id), external_transaction_id UUID NOT NULL REFERENCES external_transactions(id),
 internal_transaction_id UUID REFERENCES financial_transactions(id), status VARCHAR(30) NOT NULL, detail VARCHAR(500)
);
CREATE TABLE audit_logs (
 id UUID PRIMARY KEY, actor_id UUID REFERENCES app_users(id), action VARCHAR(80) NOT NULL, entity_type VARCHAR(50) NOT NULL,
 entity_id VARCHAR(80), metadata JSONB NOT NULL DEFAULT '{}'::jsonb, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
