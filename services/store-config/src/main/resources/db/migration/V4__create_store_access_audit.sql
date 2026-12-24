-- Rejected cross-tenant attempts (AM-15). No foreign key to store: the record must outlive the store.
CREATE TABLE store_access_audit (
    id UUID PRIMARY KEY,
    actor_subject VARCHAR(255) NOT NULL,
    token_tenant_id UUID NOT NULL,
    resource_tenant_id UUID NOT NULL,
    store_id UUID NOT NULL,
    operation VARCHAR(50) NOT NULL,
    -- TEXT because the caller chooses the header value; a length limit would let it suppress the record.
    correlation_id TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_store_access_audit_resource_tenant
    ON store_access_audit (resource_tenant_id, occurred_at);

-- Append-only for the service user, including privileges granted by default on new tables.
REVOKE ALL PRIVILEGES ON store_access_audit FROM PUBLIC;
REVOKE ALL PRIVILEGES ON store_access_audit FROM "${service_db_user}";
GRANT SELECT, INSERT ON store_access_audit TO "${service_db_user}";
