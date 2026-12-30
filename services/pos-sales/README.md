# POS Sales Service

The service records point-of-sale sales (AM-48, Sprint 3, stories AM-52 and
AM-53). It stores sales in DynamoDB (01 Data Model by Service, section 3.5)
and takes every price from Visual Catalog: a price sent by the POS is only
checked, never trusted. The contract is `contracts/openapi/pos-sales.yaml`.

## API

| Method | Path | Roles | Purpose |
| --- | --- | --- | --- |
| `POST` | `/api/v1/sales` | OWNER, CASHIER | Record a sale (`Idempotency-Key` required) |
| `GET` | `/api/v1/sales?limit=&cursor=` | OWNER, CASHIER | The tenant's sales, newest first |
| `GET` | `/api/v1/sales/{saleId}` | OWNER, CASHIER | Read one sale |
| `POST` | `/api/v1/sales/availability` | OWNER, CASHIER | Ask Inventory whether the stock covers each quantity |

`POST /api/v1/sales` is in *02 Synchronous API Specification*, section 3.4,
with the price authority rule of section 4. The two read routes are proposed by
AM-53 and need product owner approval. The availability route (AM-51) was
approved by the product owner on 2026-12-28.

## Stock availability (gRPC)

`POST /api/v1/sales/availability` calls Inventory's `StockAvailability`
service (`contracts/proto/vengaveci/inventory/v1/stock_availability.proto`)
with the caller's token in the `authorization` metadata. The call has a 500 ms
deadline and goes through a Resilience4j circuit breaker
(`inventory-availability`: last 10 calls, opens at 50 % failures after 5
calls, stays open 10 s). When Inventory is slow, down, or the breaker is open,
the route still answers 200 with `source: FALLBACK` and every item `UNKNOWN`.
Authorization and validation errors from Inventory are not failures of
Inventory: they do not count against the breaker and are returned as 403 or
400. Recording a sale never waits for this check (AM-58).

## Rules

- Each product is read from Visual Catalog with the caller's own token, so the
  catalog applies its tenant and role rules. A product that does not exist, that
  belongs to another tenant, or that is not `PUBLISHED` returns 422
  `PRODUCT_NOT_FOR_SALE` naming the line.
- `clientUnitPriceCents` must equal the current catalog price, or the sale is
  rejected with 409 `PRICE_MISMATCH` naming the line; the POS refreshes its
  catalog and retries.
- The server computes each line total (quantity times price, half up to the
  cent) and the total. Quantities are exact decimals with up to three places,
  above zero and at most 10,000 per line; a sale has 1 to 50 lines.
- `Idempotency-Key` is required and scoped to the tenant. The same key with the
  same body returns the first sale with `Idempotent-Replayed: true`, without
  reading the catalog again; with a different body it returns 409
  `IDEMPOTENCY_KEY_REUSED`. A rejected sale stores nothing, so its key stays free.
- If the catalog does not answer within `CATALOG_TIMEOUT` (2 seconds by
  default), the sale is not recorded and the answer is 503
  `CATALOG_UNAVAILABLE`.
- `paymentMethod` is `CASH` only; other methods need a product decision.
  `storeId` is stored as given and not checked against Stores and Configuration yet.

## Storage and events

One table, `SALES_TABLE_NAME` (default `pos-sales`), with `PK = TENANT#{tenantId}`
and these sort keys:

- `SALE#{saleId}`: the sale with its lines. Sale IDs are UUID version 7, so
  their text order is time order and the list needs no second index.
- `IDEMPOTENCY#{key}`: the sale ID and a SHA-256 hash of the request.
- `OUTBOX#{eventId}`: the `SaleRecorded.v1` envelope (Event Catalog format),
  with `publishStatus` `PENDING`. While pending, it also carries `GSI1PK =
  OUTBOX#PENDING` and `GSI1SK = occurredAt#eventId`, which put it in the sparse
  index `outbox-pending`.

The three items are written in one `TransactWriteItems` call, each on the
condition that it does not exist yet (ADR-005).

The outbox relay (AM-54) reads `outbox-pending` oldest first every second,
publishes each envelope to the Kafka topic `sale.recorded.v1` keyed by tenant,
and, once the broker acknowledges it, sets `publishStatus` to `PUBLISHED` and
removes it from the index. If Kafka is down, sales keep being recorded; the
event stays pending, `publishAttempts` grows, and the next run tries again.
Delivery is at least once: Inventory deduplicates by `eventId` (AM-55).
`SALES_OUTBOX_RELAY_ENABLED=false` turns the relay off.

## Configuration

Supply `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_JWK_SET_URI`, `EUREKA_SERVER_URL`,
`CATALOG_SERVICE_URL`, `KAFKA_BOOTSTRAP_SERVERS`, `INVENTORY_GRPC_TARGET`
(`host:port` of Inventory's gRPC server; `INVENTORY_GRPC_TIMEOUT` defaults to
`500ms`), and `AWS_REGION`. Other
Kafka client settings (for example MSK authentication) can be passed as
`SPRING_KAFKA_*` variables. In AWS the DynamoDB client uses the
pod's IAM role and Terraform creates the table (AM-56). Locally,
`compose.local.yml` starts `pos-sales-dynamodb` (DynamoDB Local, in memory, so
sales are lost when it stops) and sets `DYNAMODB_ENDPOINT` and
`SALES_CREATE_TABLE=true`. The default port is 8085. Readiness is down while the
table is missing.

## Swagger UI

`http://localhost:8085/swagger-ui.html` shows `contracts/openapi/pos-sales.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run `mvn -q verify` from the repository root with `-pl services/pos-sales -am`.
Integration tests need Docker: DynamoDB Local 2.5.4, Kafka 3.8 and Keycloak 24.0.5 with the
read-only realm export at `../../infra/keycloak/realm-export.json`; a stub
stands in for Visual Catalog. Security and error-response classes are copied
from the other services (OPEN-19).
