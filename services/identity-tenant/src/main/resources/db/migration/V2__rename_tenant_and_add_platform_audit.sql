DO $$
DECLARE
    has_legacy_tenants BOOLEAN := to_regclass('public.tenants') IS NOT NULL;
    has_current_tenant BOOLEAN := to_regclass('public.tenant') IS NOT NULL;
BEGIN
    IF has_legacy_tenants AND has_current_tenant THEN
        RAISE EXCEPTION 'Cannot migrate tenants: both legacy tenants and current tenant tables exist.';
    ELSIF has_legacy_tenants THEN
        IF EXISTS (SELECT 1 FROM tenants WHERE char_length(name) > 100) THEN
            RAISE EXCEPTION 'Cannot migrate tenants: a tenant name exceeds the new 100-character limit.';
        END IF;

        IF EXISTS (
            SELECT 1
            FROM tenants
            GROUP BY lower(btrim(name))
            HAVING count(*) > 1
        ) THEN
            RAISE EXCEPTION 'Cannot migrate tenants: names collide after trimming and case normalization.';
        END IF;

        ALTER TABLE tenants RENAME TO tenant;
        ALTER TABLE tenant ALTER COLUMN name TYPE VARCHAR(100);
    ELSIF has_current_tenant THEN
        IF EXISTS (SELECT 1 FROM tenant WHERE char_length(name) > 100) THEN
            RAISE EXCEPTION 'Cannot migrate tenants: a tenant name exceeds the new 100-character limit.';
        END IF;

        IF EXISTS (
            SELECT 1
            FROM tenant
            GROUP BY lower(btrim(name))
            HAVING count(*) > 1
        ) THEN
            RAISE EXCEPTION 'Cannot migrate tenants: names collide after trimming and case normalization.';
        END IF;
    ELSE
        RAISE EXCEPTION 'Cannot migrate tenants: neither the legacy tenants table nor current tenant table exists.';
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_tenant_name_normalized
    ON tenant (lower(btrim(name)));

CREATE TABLE IF NOT EXISTS platform_audit (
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
