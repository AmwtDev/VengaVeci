# Promotion Rules

Turns lots at risk of spoiling into rescue promotions that the owner reviews
(Sprint 5, AM-75; *05 Dynamic Flows*, Flow B; RF-11, RF-12, RF-15; BR-01 to
BR-03). The contract is `contracts/openapi/promotion-rules.yaml`.

## Flow

1. Inventory publishes `StockRiskDetected.v1` on `stock.risk-detected.v1`
   (AM-74). This service reads it (group `promotion-rules`) and stores one
   `PROPOSED` promotion per lot: the quantity at risk, its cost, the minimum
   price, and a suggested price. A redelivered event, or the next day's signal
   for the same lot, changes nothing. A malformed event goes straight to
   `stock.risk-detected.v1.dlq`; other failures are retried with backoff first.
2. The owner lists the proposals and approves one for a store, rejects it, or
   lets it expire. Approval writes `PromotionApproved.v1` to the outbox in the
   same transaction as the new state.
3. The owner publishes an approved promotion. Publication writes
   `PromotionPublished.v1` (payload as in *03 Event Catalog*, section 6, with
   `pickupOnly: true`). Nothing is published without approval, and the AI
   Assistant never publishes (BR-03).

A relay publishes the outbox to `promotion.approved.v1` and
`promotion.published.v1` once Kafka confirms, keyed by tenant.

## Prices (BR-02)

- **Cost:** quantity at risk times the lot's unit cost, rounded half up.
- **Minimum margin:** `PROMOTIONS_MINIMUM_MARGIN_RATE` of the cost (default
  `0.10`, pending the product owner's figure), rounded up, at least 1 cent.
- **Minimum price:** cost plus minimum margin. A lower price needs a
  `clearanceReason`, or the answer is `422 BELOW_MINIMUM_PRICE`.
- **Suggested price:** the minimum rounded up to the next 5 cents; it is used
  when the approval gives no price.

A promotion is valid from its proposal until the end of the lot's expiry day in
America/Guayaquil. A `PROPOSED` or `APPROVED` promotion past that time reads as
`EXPIRED` and can no longer be approved or published.

## Access and tenants

Only `OWNER` reads and decides promotions. `CASHIER`, `CUSTOMER`, and
`ADMIN_SAAS` get 403. The tenant always comes from the verified `tenant_id`
claim (AR-02, NFR-05); a `tenantId` in a request is ignored, and another
tenant's promotion reads as 404. Events carry the tenant in their envelope, and
the proposal is stored in that tenant.

## Storage

One DynamoDB table, `PROMOTIONS_TABLE_NAME` (default `promotion-rules`), with
`PK = TENANT#{tenantId}` and `SK = PROMOTION#{id}`, `LOT#{lotId}` (one promotion
per lot), or `OUTBOX#{eventId}`. The sparse index `outbox-pending`
(`GSI1PK = OUTBOX#PENDING`, `GSI1SK = occurredAt#eventId`) holds unpublished
events. Each decision is a conditional write on the promotion's version, so two
concurrent decisions cannot both win (`409 CONCURRENT_UPDATE`).

## Running locally

`compose.local.yml` starts `promotion-rules` on port 8087 with
`promotion-rules-dynamodb` (DynamoDB Local, in memory) and Kafka, and creates the
table because `PROMOTIONS_CREATE_TABLE=true`. The web BFF proxies it under
`/api/promotions/`. Readiness is down while the table is missing.

## Not done yet

- The store in an approval is not checked against Stores and Configuration, so
  BR-01's active-store rule still depends on the caller.
- The QA table, the Kubernetes workload, and Deploy QA.
- The MVC console, reports export, SOAP endpoint, and AI proposals of Sprint 5.

## Swagger UI

`http://localhost:8087/swagger-ui.html` shows `contracts/openapi/promotion-rules.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Tests

Run `mvn -q verify` from the repository root with
`-pl services/promotion-rules -am`. The integration test starts Keycloak,
DynamoDB Local, and Kafka with Testcontainers, so Docker must be running.
