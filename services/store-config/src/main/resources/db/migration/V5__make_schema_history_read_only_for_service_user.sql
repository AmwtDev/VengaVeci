-- The service user reads the history to validate the schema in Production, but must not rewrite it.
-- Locally one user migrates and runs the service, so it has to keep its own privileges.
DO $$
BEGIN
    IF current_user <> '${service_db_user}' THEN
        EXECUTE format('REVOKE ALL PRIVILEGES ON %I FROM %I', '${flyway:table}', '${service_db_user}');
        EXECUTE format('GRANT SELECT ON %I TO %I', '${flyway:table}', '${service_db_user}');
    END IF;
END $$;
