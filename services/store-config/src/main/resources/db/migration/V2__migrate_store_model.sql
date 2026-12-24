DO $$
DECLARE
    has_legacy_stores BOOLEAN := to_regclass('public.stores') IS NOT NULL;
    has_current_store BOOLEAN := to_regclass('public.store') IS NOT NULL;
BEGIN
    IF has_legacy_stores AND has_current_store THEN
        RAISE EXCEPTION 'Cannot migrate stores: both legacy stores and current store tables exist.';
    ELSIF has_legacy_stores THEN
        IF EXISTS (
            SELECT 1
            FROM stores
            WHERE tenant_id !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
        ) THEN
            RAISE EXCEPTION 'Cannot migrate stores: a tenant_id is not a UUID.';
        END IF;

        IF EXISTS (SELECT 1 FROM stores WHERE status NOT IN ('DRAFT', 'ACTIVE')) THEN
            RAISE EXCEPTION 'Cannot migrate stores: some rows have SUSPENDED or CLOSED status and need a product decision.';
        END IF;

        IF EXISTS (
            SELECT store_id
            FROM store_opening_hours
            GROUP BY store_id
            HAVING char_length(string_agg(
                day_of_week || '=' || to_char(opens_at, 'HH24:MI') || '-' || to_char(closes_at, 'HH24:MI'),
                ';' ORDER BY day_of_week)) > 255
        ) THEN
            RAISE EXCEPTION 'Cannot migrate stores: a serialized opening-hours schedule exceeds 255 characters.';
        END IF;

        ALTER TABLE stores RENAME TO store;
        ALTER TABLE store ALTER COLUMN tenant_id TYPE UUID USING tenant_id::UUID;
        ALTER TABLE store ALTER COLUMN owner_user_id DROP NOT NULL;
        ALTER TABLE store ALTER COLUMN city DROP NOT NULL;
        ALTER TABLE store ALTER COLUMN neighborhood DROP NOT NULL;
        ALTER TABLE store ALTER COLUMN status TYPE VARCHAR(20);
        ALTER TABLE store DROP CONSTRAINT IF EXISTS stores_tenant_id_key;
        ALTER TABLE store ADD COLUMN opening_hours VARCHAR(255);
        ALTER TABLE store DROP CONSTRAINT IF EXISTS stores_status_check;
        ALTER TABLE store ADD CONSTRAINT store_status_check CHECK (status IN ('DRAFT', 'ACTIVE'));

        UPDATE store s
        SET opening_hours = schedules.value
        FROM (
            SELECT store_id,
                   string_agg(
                       day_of_week || '=' || to_char(opens_at, 'HH24:MI') || '-' || to_char(closes_at, 'HH24:MI'),
                       ';' ORDER BY day_of_week) AS value
            FROM store_opening_hours
            GROUP BY store_id
        ) schedules
        WHERE s.id = schedules.store_id;
    ELSIF NOT has_current_store THEN
        RAISE EXCEPTION 'Cannot migrate stores: neither legacy stores nor current store table exists.';
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_store_tenant_id ON store (tenant_id);
