# Storefront and Orders

The public side of VengaVeci: customers see the rescue baskets that stores have
published and reserve them for pickup (Sprint 7, AM-77; *05 Dynamic Flows*,
Flow B; API specification 3.3; BR-04). The contract is
`contracts/openapi/storefront-orders.yaml`.

## Flow

1. Promotion Rules publishes `PromotionPublished.v1` on `promotion.published.v1`
   (AM-75). This service reads it (group `storefront-orders`) into the
   `published_promotion` projection (CQRS). A redelivered event changes nothing
   (deduplication by `eventId`). A malformed event goes straight to
   `promotion.published.v1.dlq`; other failures are retried with backoff first.
2. Anyone, signed in or not, lists a store's available baskets with
   `GET /api/v1/stores/{storeId}/promotions`. A basket is available while it is
   valid and no open order holds it. The list carries no tenant id.
3. A `CUSTOMER` places an order with `POST /api/v1/orders` and an
   `Idempotency-Key`. All baskets must belong to one store
   (`422 MULTIPLE_STORES`) and be available (`409 PROMOTION_UNAVAILABLE`, with
   the item that failed in `details`). Baskets are locked in id order, so two
   customers cannot take the same basket. The order must be picked up before
   the earliest basket expires (`pickupBy`).
4. Staff of the store's tenant move the order with
   `PATCH /api/v1/orders/{orderId}/status`:
   `CREATED → CONFIRMED → PREPARING → READY_FOR_PICKUP → PICKED_UP`, with
   `PREPARING` optional and `CANCELLED` from any open state. Any other move is
   `409 INVALID_ORDER_TRANSITION`. A cancel puts its baskets back on the
   storefront. An open order past `pickupBy` reads as `EXPIRED` and can no
   longer move (`409 ORDER_EXPIRED`).

Each order, and each status change, writes to the outbox in the same
transaction: `OrderCreated.v1`, `OrderStatusChanged.v1`, and, on pickup,
`OrderPickedUp.v1`. A relay publishes them to `order.created.v1`,
`order.status-changed.v1`, and `order.picked-up.v1` once Kafka confirms, keyed
by tenant.

## Access and tenants

| Role | Place | Read and list | Move |
| --- | --- | --- | --- |
| `CUSTOMER` | yes | only their own orders | no |
| `OWNER`, `CASHIER` | no | orders of their tenant | yes, their tenant |
| `ADMIN_SAAS`, no role | no | no | no |

A customer is the token's subject; customer tokens carry no tenant. The order
takes the tenant of its store's promotion, never one sent in the request. Staff
always act on the verified `tenant_id` claim (AR-02, NFR-05); another tenant's
order, or another customer's, reads as 404.

## Storage

PostgreSQL with Flyway. `V1` creates the projection, the processed events, the
orders with their items and status history, and the outbox. `V2` lets the
service user append items, history, and processed events, update orders, the
projection, and the outbox, and delete nothing. `V3` makes the schema history
read-only for the service user.

Outside Production the service applies pending
migrations at startup with the migration user. With the `production` profile it
only validates the schema, with its own user, and refuses to start if a
migration is missing, altered, or newer than the code: the release pipeline must
migrate first.

## Cache (Redis)

Redis caches the public read `GET /api/v1/stores/{storeId}/promotions` (requirement 11: the cache database). Each
store's current promotions are kept for `STOREFRONT_CACHE_TTL` (30 s) under a generation number. A new promotion, a
basket taken by an order or released by a cancellation moves the generation after its transaction commits, so every
cached list is dropped at once. The service still filters by the current time, and placing an order locks the rows in
PostgreSQL, so a stale list can show a basket for at most the time to live but can never sell it twice.

When Redis is slow (over 250 ms) or down, the read goes to PostgreSQL. Hits, misses, and errors are counted in the
`storefront.promotions.cache` metric. `STOREFRONT_CACHE_ENABLED=false` turns the cache off. Settings: `REDIS_HOST`,
`REDIS_PORT`, `REDIS_PASSWORD`.

## Running locally

`compose.local.yml` starts `storefront-orders` on port 8088 with
`storefront-microservice-db`, `storefront-redis` and Kafka. Set `STOREFRONT_DB_USER` and
`STOREFRONT_DB_PASSWORD` in `.env.local`. The web BFF proxies it under
`/api/storefront/`.

## Not done yet

- Only `POST /orders` is in API 3.3; the other routes are proposed and need
  the product owner's approval.
- The store is not checked against Stores and Configuration.
- An expired order keeps any basket that is still valid; nothing releases it
  yet.
- GraphQL (AM-78), WebSocket order updates (AM-79), the QA deployment (AM-80),
  and the customer screens (AM-81).

## Tests

Run `mvn -q verify` from the repository root with
`-pl services/storefront-orders -am`. The integration test starts Keycloak,
PostgreSQL, and Kafka with Testcontainers, so Docker must be running.
