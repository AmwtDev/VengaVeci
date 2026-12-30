-- Expenses and Waste (AM-64). Every row carries tenant_id and every query filters by it.
-- Money is integer cents; quantities are exact decimals with three places (01 Data Model by Service, section 2).
-- Expenses and waste are business records: never updated or deleted by the service (see V2).

CREATE TABLE expense (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    store_id UUID,
    category VARCHAR(20) NOT NULL
        CHECK (category IN ('RENT', 'UTILITIES', 'SUPPLIES', 'TRANSPORT', 'SALARIES', 'MAINTENANCE', 'TAXES',
                            'OTHER')),
    amount_cents BIGINT NOT NULL CHECK (amount_cents BETWEEN 1 AND 1000000000),
    expense_date DATE NOT NULL,
    description VARCHAR(200),
    supplier_reference VARCHAR(120),
    idempotency_key VARCHAR(100),
    request_hash CHAR(64) NOT NULL,
    recorded_by VARCHAR(255) NOT NULL,
    correlation_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CHECK (category <> 'OTHER' OR description IS NOT NULL)
);

CREATE UNIQUE INDEX ux_expense_idempotency ON expense (tenant_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_expense_tenant_date ON expense (tenant_id, expense_date);

CREATE TABLE waste_record (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    store_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL,
    note VARCHAR(200),
    idempotency_key VARCHAR(100),
    request_hash CHAR(64) NOT NULL,
    recorded_by VARCHAR(255) NOT NULL,
    correlation_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX ux_waste_record_idempotency ON waste_record (tenant_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_waste_record_tenant_occurred ON waste_record (tenant_id, occurred_at);

CREATE TABLE waste_item (
    waste_record_id UUID NOT NULL REFERENCES waste_record (id),
    tenant_id UUID NOT NULL,
    line_number INTEGER NOT NULL CHECK (line_number BETWEEN 1 AND 100),
    product_id UUID NOT NULL,
    quantity NUMERIC(14, 3) NOT NULL CHECK (quantity > 0 AND quantity <= 1000000),
    reason VARCHAR(20) NOT NULL CHECK (reason IN ('EXPIRED', 'DAMAGED', 'SPOILED', 'OTHER')),
    PRIMARY KEY (waste_record_id, line_number)
);

-- Evidence photographs live in a private S3 bucket under an unpredictable key; only metadata is kept here
-- (01 Data Model by Service, section 3.6). Filled by AM-68.
CREATE TABLE evidence_object (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    waste_record_id UUID NOT NULL REFERENCES waste_record (id),
    object_key VARCHAR(200) NOT NULL UNIQUE,
    content_type VARCHAR(60) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING_UPLOAD', 'UPLOADED')),
    size_bytes BIGINT CHECK (size_bytes BETWEEN 1 AND 10485760),
    created_at TIMESTAMPTZ NOT NULL,
    uploaded_at TIMESTAMPTZ
);

CREATE INDEX ix_evidence_object_waste ON evidence_object (tenant_id, waste_record_id);

-- Transactional outbox (ADR-005): events written with the change, published by the relay.
CREATE TABLE waste_outbox (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    aggregate_type VARCHAR(60) NOT NULL,
    aggregate_id UUID NOT NULL,
    envelope JSONB NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    publish_attempts INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX ix_waste_outbox_pending ON waste_outbox (sequence) WHERE published_at IS NULL;
