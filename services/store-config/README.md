# Stores and Configuration Service

The service provides the owner-only store configuration API under
`/api/v1/owner/stores`. Store ownership is derived from the verified Keycloak
`tenant_id` claim; the request body cannot choose the tenant.

## API

- `POST /api/v1/owner/stores` creates a store in `DRAFT`.
- `GET /api/v1/owner/stores/{storeId}` reads a store in the caller's tenant.
- `PATCH /api/v1/owner/stores/{storeId}` updates only supplied fields.
- `POST /api/v1/owner/stores/{storeId}/activation` activates a ready store.

Activation requires a non-empty `commercialName` and `city`. An active store
cannot be activated again. Only the `OWNER` realm role can use these routes;
all errors follow the shared DEC-37 format.

## Tenant isolation

`CallerTenantResolver` is the only component that reads the caller's tenant,
from the verified token. A `tenantId` in a request body is ignored. A token
without `tenant_id` receives 403, and one with a malformed value receives 401.

A request for a store of another tenant receives 403 and leaves one row in
`store_access_audit`: actor subject, token tenant, resource tenant, store ID,
operation, correlation ID, and time. The row never contains store content or
personal data. The service database user can insert and read these rows but not
change or delete them. If the row cannot be written, the request is still
denied and the service logs an error.

## Configuration

Supply `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KEYCLOAK_ISSUER_URI`,
`KEYCLOAK_JWK_SET_URI`, and `EUREKA_SERVER_URL` through the environment.
Config Server is not enabled in the QA deployment. No endpoint or credential
values are embedded in the production configuration.

Actuator exposes liveness and readiness probes; readiness includes the
database health check.

## Schema migrations

Outside Production, the service applies pending Flyway migrations at startup
with the migration user. With the `production` profile it applies none: it
validates the schema with its own user and refuses to start if a migration is
missing, altered, or newer than the code. The release pipeline must migrate
first, and the pods do not need `DB_MIGRATION_USERNAME` or
`DB_MIGRATION_PASSWORD`. An old version that restarts after the pipeline has
migrated also refuses to start.

The service user can read `flyway_schema_history` but not change it.

## Swagger UI

`http://localhost:8082/swagger-ui.html` shows `contracts/openapi/store-config.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run `mvn -q verify` from this module. Integration tests require Docker and use
PostgreSQL 16 and Keycloak 24.0.5 with the read-only realm export at
`../../infra/keycloak/realm-export.json`.

Flyway V1 preserves the original stores and opening-hours schema.
`V2__migrate_store_model.sql` upgrades it to the current tenant-scoped store
model while retaining legacy owner IDs and opening-hours rows. Keep applied
migrations immutable; add a new version for schema changes.

Role and tenant rules live in `StoreAccessPolicy`, which denies anything it does
not list. The criterion-to-test mapping is in `docs/testing/rbac-test-matrix.md`.

Security and error-response classes are repeated in both services; extracting
them to a shared module is tracked as technical debt (OPEN-19).
