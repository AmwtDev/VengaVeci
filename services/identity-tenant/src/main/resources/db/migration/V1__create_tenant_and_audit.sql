CREATE TABLE tenant (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status = 'ACTIVE'),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX uq_tenant_name_normalized
    ON tenant (lower(btrim(name)));

CREATE TABLE memberships (
    id UUID PRIMARY KEY,
    user_id VARCHAR(255) NOT NULL,
    tenant_id UUID NOT NULL REFERENCES tenant (id),
    role VARCHAR(16) NOT NULL CHECK (role IN ('OWNER', 'CASHIER')),
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX uq_memberships_one_active_per_user
    ON memberships (user_id)
    WHERE status = 'ACTIVE';

CREATE INDEX ix_memberships_tenant_id ON memberships (tenant_id);

CREATE TABLE platform_audit (
    id UUID PRIMARY KEY,
    actor_subject VARCHAR(255) NOT NULL,
    operation VARCHAR(100) NOT NULL,
    target_id UUID NOT NULL,
    justification TEXT,
    correlation_id TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);

GRANT USAGE ON SCHEMA public TO "${service_db_user}";
GRANT SELECT, INSERT ON tenant TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE, DELETE ON memberships TO "${service_db_user}";
REVOKE ALL PRIVILEGES ON platform_audit FROM PUBLIC;
REVOKE ALL PRIVILEGES ON platform_audit FROM "${service_db_user}";
GRANT SELECT, INSERT ON platform_audit TO "${service_db_user}";
