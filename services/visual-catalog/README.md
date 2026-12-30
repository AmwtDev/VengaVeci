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

## Product changes over MQTT

Requirement 15 (MQTT, AM-57). When a product on sale is published, changes its name, unit or price, or is withdrawn,
the service publishes its latest state to `vengaveci/tenants/{tenantId}/catalog/products/{productId}` with QoS 1 and
the retained flag, after the transaction commits. A POS terminal that connects reads the latest state of every product
of its tenant and then each change. Changes to drafts and to descriptions send nothing. The message is described in
`contracts/asyncapi/catalog-product-changes.yaml`.

Mosquitto's ACL lets the `catalog` user write every tenant's topics and a POS user named after its tenant id read only
its own (`infra/mosquitto/acl`). A broker failure never blocks a change: it is logged and counted in
`catalog.mqtt.published{result=error}`. Settings: `CATALOG_MQTT_ENABLED` (off by default), `MQTT_BROKER_URL`,
`MQTT_USERNAME`, `MQTT_PASSWORD`. Locally, `compose.local.yml` starts `mosquitto` on port 1883 and sets the catalog
user's password from `CATALOG_MQTT_PASSWORD` in `.env.local`. Not in QA yet: AWS IoT Core or a Mosquitto pod comes
with the POS clients.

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
