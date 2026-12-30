# Identity and Tenant Service

The service validates Keycloak access tokens and creates tenants. Keycloak
remains the identity provider and password store.

## API

`POST /api/v1/tenants` accepts `name` (2-100 characters) and `ownerEmail`.
It requires the `ADMIN_SAAS` realm role and rejects tokens with a `tenant_id`
claim. The owner email is validated but is not used to create a membership or
send an invitation; those operations belong to AM-34.

The rule lives in `TenantAccessPolicy`. The criterion-to-test mapping is in
`docs/testing/rbac-test-matrix.md`.

Tenant names are trimmed and compared case-insensitively. A successful request
stores the tenant and its `CREATE_TENANT` audit row in the same transaction.
Rejected requests also create one audit row. Audit rows contain only the actor,
operation, target, justification, correlation ID, and timestamp.

Errors use the DEC-37 fields `code`, `message`, `details`, `correlationId`, and
`timestamp`. Authentication requires the `vengaveci` realm issuer, its JWKS,
and the `vengaveci-api` audience.

## Configuration

Provide configuration through environment variables; no credential or service
URL is stored in this module. Config Server integration is not enabled in the
QA deployment.

| Variable | Purpose |
| --- | --- |
| `KEYCLOAK_ISSUER_URI` | Issuer URI for realm `vengaveci` |
| `KEYCLOAK_JWK_SET_URI` | Realm JWKS URI |
| `KEYCLOAK_ADMIN_CLIENT_ID` | Confidential service-account client identifier |
| `KEYCLOAK_ADMIN_CLIENT_SECRET` | Client-credentials secret for the Keycloak admin client |
| `KEYCLOAK_SERVER_BASE_URI` | Optional internal Keycloak base URI for administrative calls |
| `DB_URL` | PostgreSQL JDBC URL |
| `DB_USERNAME` | Service database role |
| `DB_PASSWORD` | Service database credential |
| `DB_MIGRATION_USERNAME` | Separate database role that owns and migrates the schema |
| `DB_MIGRATION_PASSWORD` | Migration database credential |
| `CONFIG_SERVER_URL` | Spring Cloud Config Server URI |
| `EUREKA_SERVER_URL` | Eureka service URL |

The migration role and service role must be distinct. The service role must not
own `platform_audit`; migration `V2` grants it only `SELECT` and `INSERT` on
that table. The migration also grants the service role the schema and tenant
permissions required by this service.

The Keycloak admin client is reusable by AM-34 through
`KeycloakAdminAdapter.getAccessToken()`. Tenant creation does not call Keycloak.

## Schema migrations

Outside Production, the service applies pending Flyway migrations at startup
with the migration user. With the `production` profile it applies none: it
validates the schema with its own user and refuses to start if a migration is
missing, altered, or newer than the code. The release pipeline must migrate
first, and the pods do not need `DB_MIGRATION_USERNAME` or
`DB_MIGRATION_PASSWORD`. An old version that restarts after the pipeline has
migrated also refuses to start.

The service user can read `flyway_schema_history` but not change it.

## Local startup

Copy `.env.local.example` to `.env.local`, set the local Keycloak admin and
database credentials, then start the dependencies with
`scripts/local-up.ps1`. Start the services with
`scripts/local-up-microservices.ps1` from the repository root. This script waits
for the `vengaveci` realm, obtains the generated `identity-tenant` client secret
without writing it to the repository or `.env.local`, grants its service account
only `manage-users`, `query-users`, and `view-realm`, and waits for identity
readiness.

The local Compose stack uses Keycloak 24.0.5, matching the Keycloak version used
by the integration tests. The service container uses the internal Keycloak URL
for JWKS and admin API calls, while `KEYCLOAK_ISSUER_URI` must match the issuer
inside tokens (the host URL in the local setup).
For local convenience, Compose uses one database user for both Flyway and the
service. Testcontainers exercises the separate migration and runtime users and
verifies the audit-table restrictions. Production must use separate database
credentials as described above.

## Health

Actuator exposes `/actuator/health/liveness` and
`/actuator/health/readiness`. Readiness includes the database health check;
liveness does not.

## Swagger UI

`http://localhost:8081/swagger-ui.html` shows `contracts/openapi/identity-tenant.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run from this module:

```powershell
mvn -q verify
```

Integration tests use Testcontainers with PostgreSQL and Keycloak 24.0.5. The
Keycloak realm is imported from `../../infra/keycloak/realm-export.json`; the
export is read-only and contains no client secret. Docker must be available.

Flyway V1 preserves the original tenants and memberships schema.
`V2__rename_tenant_and_add_platform_audit.sql` upgrades that schema to the
current model and adds the append-only audit table. V3 supplies a default for
the legacy `updated_at` column so new tenant inserts remain compatible. Keep
applied migrations immutable; add a new version for schema changes.
