-- Expenses, waste records, and their items are append-only for the service user. Evidence metadata and the outbox
-- change state, so they can be updated. Nothing can be deleted. Run as the migration user.
GRANT USAGE ON SCHEMA public TO "${service_db_user}";

REVOKE ALL PRIVILEGES ON expense, waste_record, waste_item, evidence_object, waste_outbox FROM PUBLIC;
REVOKE ALL PRIVILEGES ON expense, waste_record, waste_item, evidence_object, waste_outbox
    FROM "${service_db_user}";

GRANT SELECT, INSERT ON expense, waste_record, waste_item TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE ON evidence_object, waste_outbox TO "${service_db_user}";
