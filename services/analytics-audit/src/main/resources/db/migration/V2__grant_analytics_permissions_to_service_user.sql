-- The audit trail is append-only for the service user. The daily read model is derived data that a rebuild
-- replaces, so the service user may change and delete it. Run as the migration user.
GRANT USAGE ON SCHEMA public TO "${service_db_user}";

REVOKE ALL PRIVILEGES ON audit_event, daily_metric FROM PUBLIC;
REVOKE ALL PRIVILEGES ON audit_event, daily_metric FROM "${service_db_user}";

GRANT SELECT, INSERT ON audit_event TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE, DELETE ON daily_metric TO "${service_db_user}";
