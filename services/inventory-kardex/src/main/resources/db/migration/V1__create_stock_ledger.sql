-- Inventory and Stock Ledger (AM-49). Every row carries tenant_id and every query filters by it.
-- Quantities are exact decimals with three places (kilograms, liters, units); money is integer cents.

-- One stock receipt (a delivery from a supplier). The idempotency key makes a retried request store once.
CREATE TABLE stock_receipt (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    idempotency_key VARCHAR(100),
    request_hash CHAR(64) NOT NULL,
    supplier_reference VARCHAR(120),
    received_at TIMESTAMPTZ NOT NULL,
    recorded_by VARCHAR(255) NOT NULL,
    correlation_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX ux_stock_receipt_idempotency
    ON stock_receipt (tenant_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- A lot (the glossary's batch) keeps its own cost and dates.
CREATE TABLE inventory_lot (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    receipt_id UUID NOT NULL REFERENCES stock_receipt (id),
    line_number INTEGER NOT NULL CHECK (line_number > 0),
    product_id UUID NOT NULL,
    quantity_received NUMERIC(14, 3) NOT NULL CHECK (quantity_received > 0),
    unit_cost_cents BIGINT NOT NULL CHECK (unit_cost_cents BETWEEN 0 AND 100000000),
    expires_on DATE,
    received_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (receipt_id, line_number)
);

CREATE INDEX ix_inventory_lot_product ON inventory_lot (tenant_id, product_id);

-- The stock ledger (kardex): immutable movements. The sequence orders them and backs the cursor.
CREATE TABLE inventory_movement (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    product_id UUID NOT NULL,
    lot_id UUID REFERENCES inventory_lot (id),
    movement_type VARCHAR(20) NOT NULL
        CHECK (movement_type IN ('RECEIPT', 'SALE', 'WASTE', 'ADJUSTMENT')),
    quantity_delta NUMERIC(14, 3) NOT NULL CHECK (quantity_delta <> 0),
    balance_after NUMERIC(14, 3) NOT NULL,
    unit_cost_cents BIGINT CHECK (unit_cost_cents BETWEEN 0 AND 100000000),
    reference_type VARCHAR(40) NOT NULL,
    reference_id VARCHAR(100) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL,
    correlation_id TEXT NOT NULL,
    CHECK (movement_type <> 'RECEIPT' OR (quantity_delta > 0 AND lot_id IS NOT NULL))
);

CREATE INDEX ix_inventory_movement_product ON inventory_movement (tenant_id, product_id, sequence DESC);

-- Balance projection, derived from the movements and updated in the same transaction.
CREATE TABLE inventory_balance (
    tenant_id UUID NOT NULL,
    product_id UUID NOT NULL,
    on_hand NUMERIC(14, 3) NOT NULL,
    last_movement_sequence BIGINT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (tenant_id, product_id)
);

-- Transactional outbox (ADR-005): events written with the change, published later by a relay.
CREATE TABLE inventory_outbox (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    aggregate_type VARCHAR(60) NOT NULL,
    aggregate_id UUID NOT NULL,
    envelope JSONB NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    publish_attempts INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX ix_inventory_outbox_pending ON inventory_outbox (occurred_at) WHERE published_at IS NULL;
