# Identity and Tenant Service

The service validates Keycloak access tokens and creates tenants. Keycloak
remains the identity provider and password store.

## API

`POST /api/v1/tenants` accepts `name` (2-100 characters) and `ownerEmail`.
It requires the `ADMIN_SAAS` realm role and rejects tokens with a `tenant_id`
claim. The owner email is validated but is not used to create a membership or
send an invitation; those operations belong to AM-34.

Tenant names are trimmed and compared case-insensitively. A successful request
stores the tenant and its `CREATE_TENANT` audit row in the same transaction.
Rejected requests also create one audit row. Audit rows contain only the actor,
operation, target, justification, correlation ID, and timestamp.

Errors use the DEC-37 fields `code`, `message`, `details`, `correlationId`, and
`timestamp`. Authentication requires the `vengaveci` realm issuer, its JWKS,
and the `vengaveci-api` audience.

## Configuration

Provide configuration by environment variable or the Config Server; no
credential or service URL is stored in this module.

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
own `platform_audit`; migration `V1` grants it only `SELECT` and `INSERT` on
that table. The migration also grants the service role the schema and tenant
permissions required by this service.

The Keycloak admin client is reusable by AM-34 through
`KeycloakAdminAdapter.getAccessToken()`. Tenant creation does not call Keycloak.

## Health

Actuator exposes `/actuator/health/liveness` and
`/actuator/health/readiness`. Readiness includes the database health check;
liveness does not.

## Verification

Run from this module:

```powershell
mvn -q verify
```

Integration tests use Testcontainers with PostgreSQL and Keycloak 24.0.5. The
Keycloak realm is imported from `../../infra/keycloak/realm-export.json`; the
export is read-only and contains no client secret. Docker must be available.

The initial Flyway migration is
`src/main/resources/db/migration/V1__create_tenant_and_audit.sql`.
