-- The service user reads global data, changes products without deleting them (business data is never
-- physically deleted without audit), and appends audit records. Run as the migration user.
GRANT USAGE ON SCHEMA public TO "${service_db_user}";

REVOKE ALL PRIVILEGES ON category, product_template, product, catalog_access_audit FROM PUBLIC;
REVOKE ALL PRIVILEGES ON category, product_template, product, catalog_access_audit
    FROM "${service_db_user}";

GRANT SELECT ON category, product_template TO "${service_db_user}";
GRANT SELECT, INSERT, UPDATE ON product TO "${service_db_user}";
GRANT SELECT, INSERT ON catalog_access_audit TO "${service_db_user}";
