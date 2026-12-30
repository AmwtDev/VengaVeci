# Inventory and Stock Ledger Service

The service owns stock (AM-48, Sprint 3): stock receipts from suppliers, the
lots they create, the stock ledger (kardex), and the on-hand balance of each
product. Prices belong to Visual Catalog; this service keeps quantities and
unit costs. The contract is `contracts/openapi/inventory-kardex.yaml`.

## API

| Method | Path | Roles | Purpose |
| --- | --- | --- | --- |
| `POST` | `/api/v1/inventory/receipts` | OWNER | Record a stock receipt (AM-49) |
| `GET` | `/api/v1/inventory/kardex?productId=&limit=&cursor=` | OWNER | Balance and movements of one product, newest first (AM-50) |
| `GET` | `/api/v1/inventory/balances?productId=` | OWNER, CASHIER | On-hand balances, for some products or all |

The receipt and kardex routes are in *02 Synchronous API Specification*,
section 3.4. The balances route is proposed by AM-49 so the POS can show stock,
and needs product owner approval. The specification also allows an
"authorized CASHIER" on the kardex; that waits for the owner setting that
grants it, so CASHIER is denied there for now.

## Rules

- Quantities are exact decimals with three places (units, kilograms, liters),
  above zero and at most 1,000,000 per line. Unit costs are integer cents.
- Each receipt line becomes a lot with its own cost and optional expiry date,
  and one `RECEIPT` movement. A receipt has 1 to 100 lines.
- Movements are immutable. The service database user can insert and read
  receipts, lots, and movements, but not change or delete them; only the
  balance projection and the outbox can be updated.
- The balance is updated in the same transaction as the movement. Lines are
  applied in product order so two receipts never wait on each other's locks.
- `Idempotency-Key` (optional, scoped to the tenant): the same key with the
  same body returns the first receipt with `Idempotent-Replayed: true`; with a
  different body it returns 409 `IDEMPOTENCY_KEY_REUSED`.
- `receivedAt` defaults to now and can be at most 5 minutes in the future.
- The kardex pages with an opaque `cursor`; `nextCursor` is null on the last page.

## Events

Each receipt writes one `StockReceived.v1` envelope (Event Catalog format) to
`inventory_outbox` in the same transaction (ADR-005). A relay (AM-74) publishes
the outbox every second, oldest first, to `stock.received.v1` and
`stock.risk-detected.v1`, keyed by tenant, and marks each row published once
Kafka acknowledges it. Delivery is at least once; consumers deduplicate by
`eventId`. Rows are locked with `FOR UPDATE SKIP LOCKED`, so replicas never
publish the same row twice in one run.

### Spoilage risk (AM-74, RF-11)

Every 30 minutes a job looks for lots expiring within 3 days
(`INVENTORY_RISK_HORIZON_DAYS`) of products with stock, in every tenant, and
applies `SpoilageRiskPolicy`:

1. **Stock by lot.** The shop sells the first-expiring stock first, so the
   balance sits in the lots that expire last; lots with no expiry count as last.
   Expired lots are left out (that stock is waste, not a promotion).
2. **Turnover.** Average daily sales over the last 14 days
   (`INVENTORY_RISK_LOOKBACK_DAYS`), counted from the start of the store day in
   America/Guayaquil.
3. **Shelf life.** Expected sales until expiry are that average times the days
   left, today included; they empty the earliest lots first.

What a lot still holds after those sales is the quantity at risk. Each lot at
risk gets one `StockRiskDetected.v1` per store day (table `stock_risk_signal`),
written with its outbox row in one transaction, with `productId`, `lotId`,
`expiresOn`, `daysToExpiry`, `quantityInLot`, `quantityAtRisk`,
`averageDailySales`, `unitCostCents` and `detectedOn`. Promotion Rules consumes
it (Flow B). `INVENTORY_RISK_ENABLED=false` turns the job off.

The service consumes `SaleRecorded.v1` from the Kafka topic `sale.recorded.v1`
(consumer group `inventory-kardex`, AM-55). For each sale it inserts one `SALE`
movement per product with a negative quantity, lowers the balance (which may go
below zero, so no sale is lost), and records the event ID in `processed_event`,
all in one transaction. The offset is committed after that transaction, and a
redelivered event changes nothing. A failing event is retried with exponential
backoff for up to 10 seconds and then sent to `sale.recorded.v1.dlq`; a
malformed event goes there at once.

It also consumes `WasteRecorded.v1` from the topic `waste.recorded.v1` (same
consumer group, AM-67), published by Expenses and Waste. Each item becomes one
`WASTE` movement with a negative quantity and the reference `WASTE_RECORD`,
dated when the waste happened (`payload.occurredAt`), with the same
deduplication, retries, and dead-letter topic `waste.recorded.v1.dlq`.
`INVENTORY_EVENTS_ENABLED=false` turns both consumers off.

## Stock availability (gRPC)

The service also runs a gRPC server on `INVENTORY_GRPC_PORT` (default 9084)
with `StockAvailability.CheckAvailability`, defined in
`contracts/proto/vengaveci/inventory/v1/stock_availability.proto` (AM-51).
POS Sales calls it to show stock before a sale. The caller sends its Keycloak
token as `authorization: Bearer <token>` metadata; it is verified with the same
decoder as the REST API and the READ_BALANCES rule applies (OWNER, CASHIER).
A missing or invalid token gives `UNAUTHENTICATED`, another role or a token
without tenant `PERMISSION_DENIED`, and bad items (1 to 100, UUID products,
positive quantities with up to 3 decimals) `INVALID_ARGUMENT`. A product with
no movements counts as 0. The server is plaintext, for use inside the cluster
network only.

## Tenant isolation

`CallerTenantResolver` reads the tenant only from the verified `tenant_id`
claim; a `tenantId` in a body is ignored. Every query filters by tenant, so a
product of another tenant shows no stock. A token without `tenant_id` receives
403 on every route, and a malformed one 401. Role rules live in
`InventoryAccessPolicy`, which denies anything it does not list.

## Configuration

Supply `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KEYCLOAK_ISSUER_URI`,
`KEYCLOAK_JWK_SET_URI`, `KAFKA_BOOTSTRAP_SERVERS`, and `EUREKA_SERVER_URL`;
`INVENTORY_GRPC_PORT` is optional (9084). Locally, `compose.local.yml`
starts `inventory-microservice-db` with `INVENTORY_DB_USER` and
`INVENTORY_DB_PASSWORD` from `.env.local`. The default port is 8084. The QA
deployment of this service is not configured yet (AM-56).

## Swagger UI

`http://localhost:8084/swagger-ui.html` shows `contracts/openapi/inventory-kardex.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run `mvn -q verify` from the repository root with `-pl services/inventory-kardex -am`.
Integration tests need Docker: PostgreSQL 16, Kafka 3.8 and Keycloak 24.0.5 with the
read-only realm export at `../../infra/keycloak/realm-export.json`.

Flyway owns the schema: `V1` the ledger tables and outbox, `V2` the
service-user grants, `V3` `processed_event` (insert and read only),
`V4` `stock_risk_signal`, `V5` the read-only schema history. Keep applied migrations immutable. Outside Production
the service applies pending migrations at startup with the migration user. With
the `production` profile it only validates the schema, with its own user, and
refuses to start if a migration is missing, altered, or newer than the code: the
release pipeline must migrate first. Security and
error-response classes are copied from the other services; extracting them to
a shared module is tracked as technical debt (OPEN-19).
