# Identity and Tenant Service

The service validates Keycloak access tokens and stores tenant and membership
data locally. Keycloak remains the source of authentication and passwords.

## Architecture

- `domain`: tenant and membership models and invariants.
- `application`: use cases, persistence ports, and the Keycloak administration
  port.
- `adapter/in/web`: `/api/v1` REST endpoints, authentication/authorization, and
  HTTP error mapping.
- `adapter/out/persistence`: JPA repositories and Flyway-managed PostgreSQL
  schema.
- `adapter/out/keycloak`: Keycloak Admin REST API integration used only when
  provisioning an owner.

The MVP supports one active tenant membership per Keycloak user. PostgreSQL
enforces this with a partial unique index. `/api/v1/auth/me` reads the active
membership from the local database; it does not call Keycloak.

## Configuration

Set these environment variables before starting the service; there are no
secret defaults:

| Variable | Purpose |
| --- | --- |
| `KEYCLOAK_ISSUER_URI` | Expected issuer and realm URL |
| `KEYCLOAK_IDENTITY_CLIENT_SECRET` | `identity-tenant` service-account credential (`IDENTITY_CLIENT_SECRET` is accepted as a local-stack compatibility alias) |
| `DB_URL` | PostgreSQL JDBC URL |
| `DB_USERNAME` | PostgreSQL username |
| `DB_PASSWORD` | PostgreSQL password |

The `identity-tenant` service account must be granted the least-privilege
Keycloak realm-management permissions required to create and delete users and
assign realm roles. The checked-in realm export grants `query-users`,
`view-users`, `manage-users`, and `view-realm` to this service account.
`view-realm` is needed to look up the `OWNER` realm-role representation before
assigning it. The account does not receive `realm-admin`. Owner creation sets
the `tenant_id` attribute, assigns the `OWNER` realm role, and requires
`UPDATE_PASSWORD`; sending the invitation link is pending SMTP delivery.

The `local` profile uses port `8081` and a local PostgreSQL URL when `DB_URL`
is not set. Its username and password accept the canonical `DB_USERNAME` and
`DB_PASSWORD` variables, with `IDENTITY_DB_USER` and `IDENTITY_DB_PASSWORD`
as compatibility names for the local Compose stack. Keycloak issuer and
service-account secret remain required environment variables.

## API

- `POST /api/v1/tenants`: requires `ADMIN_SAAS`.
- `POST /api/v1/tenants/{tenantId}/owner-invitations`: requires `ADMIN_SAAS`.
  The response notes that invitation delivery is pending SMTP.
- `GET /api/v1/tenants/{tenantId}`: requires `ADMIN_SAAS` or a matching
  `tenant_id` claim.
- `GET /api/v1/auth/me`: returns the token subject, tenant, roles, and active
  local membership.

Tokens must have the configured issuer, the `vengaveci-api` audience, and a
non-empty `tenant_id` claim. Requests with invalid tokens receive `401`;
authorization failures receive `403`. Identity does not implement login;
clients authenticate directly with Keycloak.

## Verification

Run module tests from the repository root:

```powershell
mvn -q -pl services/identity-tenant -am verify
```

The PostgreSQL integration test uses Testcontainers and requires Docker.

## Migration rollback

Flyway migration `V1` is additive. Rolling the application back can leave the
new tables in place; the previous application version does not use them. For a
shared database, restore a pre-migration backup if the schema itself must be
reverted. On a disposable database only, stop the service and drop
`memberships` before `tenants`, then recreate the database so Flyway can apply
`V1` again. Do not remove Flyway history manually on a shared database.
