# Visual Catalog Service

The service owns the product catalog (AM-35, Sprint 2): global categories and
product templates, and each tenant's own products with their price and
publication status. It does not keep stock levels; Inventory and Stock Ledger
does. The contract is `contracts/openapi/visual-catalog.yaml`.

## API

| Method | Path | Roles | Purpose |
| --- | --- | --- | --- |
| `GET` | `/api/v1/catalog/categories` | OWNER, CASHIER | List the global categories |
| `GET` | `/api/v1/catalog/templates?categoryCode=` | OWNER | List the global product templates |
| `POST` | `/api/v1/catalog/products` | OWNER | Create a `DRAFT` product, from a template or from scratch |
| `GET` | `/api/v1/catalog/products?status=&categoryCode=` | OWNER, CASHIER | List the tenant's products |
| `GET` | `/api/v1/catalog/products/{productId}` | OWNER, CASHIER | Read one product |
| `PATCH` | `/api/v1/catalog/products/{productId}` | OWNER | Change name, description, category, unit, or price |
| `POST` | `/api/v1/catalog/products/{productId}/publication` | OWNER | `DRAFT` to `PUBLISHED` |
| `POST` | `/api/v1/catalog/products/{productId}/withdrawal` | OWNER | `PUBLISHED` to `DRAFT` |

Only `POST /api/v1/catalog/products` is listed in *02 Synchronous API
Specification*, section 3.4. The other routes are proposed by AM-39 and need
product owner approval before that page is updated.

## Rules

- Prices are integer cents (`priceCents`), from 0 to 100,000,000. Templates
  carry no price: the price belongs to the tenant.
- With `templateId`, a missing `categoryCode`, `name`, `description`, or
  `unitOfMeasure` takes the template's value. Without it, `categoryCode`,
  `name`, and `unitOfMeasure` are required (400 `VALIDATION_ERROR`).
- A tenant adopts each template once, and product names are unique per tenant
  ignoring case (409 `PRODUCT_ALREADY_EXISTS`).
- An unknown template or category returns 422 `REFERENCE_NOT_FOUND`, with the
  field in `details`.
- Publication needs a name and a price above zero (422 `PRODUCT_NOT_READY`).
  Publishing a published product, or withdrawing a draft, returns 409
  `INVALID_STATE_TRANSITION`.
- Products are never deleted: the service database user has no `DELETE`.

## Tenant isolation

`CallerTenantResolver` reads the tenant only from the verified `tenant_id`
claim; a `tenantId` in a body is ignored. A token without `tenant_id` receives
403 on every route, and a malformed one 401. Role rules live in
`CatalogAccessPolicy`, which denies anything it does not list: CASHIER reads
because the POS sells the products, and ADMIN_SAAS moderation waits for a
justification flow.

A request for another tenant's product returns 403 and leaves one row in
`catalog_access_audit` (actor, token tenant, resource tenant, product ID,
operation, correlation ID, time), never product content. The service user can
insert and read these rows but not change or delete them.

## Configuration

Supply `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KEYCLOAK_ISSUER_URI`,
`KEYCLOAK_JWK_SET_URI`, and `EUREKA_SERVER_URL`. In QA and Production the
database is Supabase PostgreSQL: use its connection string with
`sslmode=require` in `DB_URL`, kept in Secrets Manager (AM-40). Locally,
`compose.local.yml` starts `catalog-microservice-db` with `CATALOG_DB_USER`
and `CATALOG_DB_PASSWORD` from `.env.local`. The default port is 8083.

## Swagger UI

`http://localhost:8083/swagger-ui.html` shows `contracts/openapi/visual-catalog.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run `mvn -q verify` from the repository root with `-pl services/visual-catalog -am`.
Integration tests need Docker: PostgreSQL 16 and Keycloak 24.0.5 with the
read-only realm export at `../../infra/keycloak/realm-export.json`.

Flyway owns the schema: `V1` categories and templates (synthetic starter set),
`V2` products, `V3` the access audit, `V4` the service-user grants, `V5` the
read-only schema history. Keep applied migrations immutable. Outside Production
the service applies pending migrations at startup with the migration user. With
the `production` profile it only validates the schema, with its own user, and
refuses to start if a migration is missing, altered, or newer than the code: the
release pipeline must migrate first.

Product media in S3 (`ProductMedia`) and `CatalogAssignment` from the data
model are not implemented yet. Security and error-response classes are copied
from the other services; extracting them to a shared module is tracked as
technical debt (OPEN-19).
