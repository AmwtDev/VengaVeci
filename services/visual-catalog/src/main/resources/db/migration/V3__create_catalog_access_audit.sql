-- Rejected cross-tenant attempts on products. No foreign key to product: the record must outlive it.
CREATE TABLE catalog_access_audit (
    id UUID PRIMARY KEY,
    actor_subject VARCHAR(255) NOT NULL,
    token_tenant_id UUID NOT NULL,
    resource_tenant_id UUID NOT NULL,
    product_id UUID NOT NULL,
    operation VARCHAR(50) NOT NULL,
    -- TEXT because the caller chooses the header value; a length limit would let it suppress the record.
    correlation_id TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_catalog_access_audit_resource_tenant
    ON catalog_access_audit (resource_tenant_id, occurred_at);
