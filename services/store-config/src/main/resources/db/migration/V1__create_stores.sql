CREATE TABLE store (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    commercial_name VARCHAR(120) NOT NULL,
    city VARCHAR(100),
    neighborhood VARCHAR(100),
    opening_hours VARCHAR(255),
    pickup_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_store_tenant_id ON store (tenant_id);
