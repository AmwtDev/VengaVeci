-- Events from other services that Inventory already applied (AM-55). The event ID is the deduplication key
-- (03 Event Catalog, section 5); the row is written in the same transaction as the movements it caused.
CREATE TABLE processed_event (
    event_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL
);

REVOKE ALL PRIVILEGES ON processed_event FROM PUBLIC;
REVOKE ALL PRIVILEGES ON processed_event FROM "${service_db_user}";
GRANT SELECT, INSERT ON processed_event TO "${service_db_user}";
