-- Storefront and Orders (Sprint 7, AM-77). The portal is a public marketplace across tenants: the projection holds
-- every published promotion, and each order carries the tenant of its store.

-- CQRS projection of PromotionPublished.v1 (S7-02). order_id names the open order that holds the basket.
CREATE TABLE published_promotion (
    promotion_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    store_id UUID NOT NULL,
    title VARCHAR(80) NOT NULL,
    items JSONB NOT NULL,
    price_cents BIGINT NOT NULL CHECK (price_cents > 0),
    valid_from TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NOT NULL CHECK (valid_until > valid_from),
    published_at TIMESTAMPTZ NOT NULL,
    order_id UUID
);

CREATE INDEX ix_published_promotion_store ON published_promotion (store_id, valid_until);
CREATE INDEX ix_published_promotion_order ON published_promotion (order_id) WHERE order_id IS NOT NULL;

-- Consumer deduplication by eventId (03 Event Catalog, section 5).
CREATE TABLE processed_event (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(60) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);

-- Pickup orders at a single store (BR-04). customer_id is the Keycloak subject; no other customer data is kept.
CREATE TABLE pickup_order (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id UUID NOT NULL UNIQUE,
    tenant_id UUID NOT NULL,
    store_id UUID NOT NULL,
    customer_id VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN
        ('CREATED', 'CONFIRMED', 'PREPARING', 'READY_FOR_PICKUP', 'PICKED_UP', 'CANCELLED')),
    total_cents BIGINT NOT NULL CHECK (total_cents > 0),
    pickup_by TIMESTAMPTZ NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    correlation_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX ux_pickup_order_idempotency ON pickup_order (customer_id, idempotency_key);
CREATE INDEX ix_pickup_order_tenant ON pickup_order (tenant_id, sequence);
CREATE INDEX ix_pickup_order_customer ON pickup_order (customer_id, sequence);

CREATE TABLE pickup_order_item (
    order_id UUID NOT NULL REFERENCES pickup_order (id),
    line_number INTEGER NOT NULL CHECK (line_number BETWEEN 1 AND 20),
    promotion_id UUID NOT NULL,
    title VARCHAR(80) NOT NULL,
    price_cents BIGINT NOT NULL CHECK (price_cents > 0),
    PRIMARY KEY (order_id, line_number)
);

-- Every status change, for the store's history and audits.
CREATE TABLE pickup_order_status_change (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES pickup_order (id),
    from_status VARCHAR(20) NOT NULL,
    to_status VARCHAR(20) NOT NULL,
    changed_by VARCHAR(255) NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_pickup_order_status_change_order ON pickup_order_status_change (order_id, sequence);

-- Transactional outbox (ADR-005): events written with the change, published by the relay.
CREATE TABLE storefront_outbox (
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

CREATE INDEX ix_storefront_outbox_pending ON storefront_outbox (sequence) WHERE published_at IS NULL;
