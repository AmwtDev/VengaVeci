# Analytics and Audit

Keeps the audit trail of every domain event, the owner's daily indicators, and a
raw event archive for Athena (Sprint 4, AM-83; *01 Data Model by Service*,
3.10). The contract is `contracts/openapi/analytics-audit.yaml`.

## Flow

1. The service reads every domain topic that the services publish today
   (`ANALYTICS_EVENT_TOPICS`, group `analytics-audit`): sales, stock, waste,
   promotions, and pickup orders.
2. Each event is checked against the envelope of the *03 Event Catalog*. Events
   that feed an indicator must carry the payload field it sums. A malformed
   event goes straight to `{topic}.dlq`; other failures are retried with
   backoff first. The customer id of order events is removed, because no
   indicator needs it.
3. The event is written to the raw archive, then appended to the audit trail
   and its day of the read model is recalculated, in one transaction. A
   redelivered event is archived again under the same key and changes nothing
   else.

## Indicators

One row per tenant and business day in America/Guayaquil (a sale at 22:30 local
time counts on that day):

| Field | From |
| --- | --- |
| `salesCount`, `salesTotalCents` | `SaleRecorded.v1` |
| `wasteRecords`, `wasteLines` | `WasteRecorded.v1` |
| `ordersCreated` | `OrderCreated.v1` |
| `ordersPickedUp`, `ordersPickedUpTotalCents` | `OrderPickedUp.v1` |
| `ordersCancelled` | `OrderStatusChanged.v1` to `CANCELLED` |
| `promotionsPublished` | `PromotionPublished.v1` |

Every day is calculated from the audit trail with the same query, after each
event and on a rebuild, so the two always agree.

## API

All routes are `OWNER` only and use the tenant of the verified `tenant_id`
claim (AR-02, NFR-05); a `tenantId` in the request is ignored. `CASHIER`,
`CUSTOMER`, and `ADMIN_SAAS` get 403.

- `GET /api/v1/analytics/daily?from=&to=`: every day of the range (at most 92),
  with zeros on days without events, and the range totals.
- `GET /api/v1/audit/events?eventType=&cursor=&limit=`: the audit trail, newest
  first, without the event payloads.
- `POST /api/v1/analytics/rebuild`: drops the tenant's read model and
  calculates it again from the trail (S4-11).

## Storage

- **PostgreSQL** (Aurora in QA, as in the Sprint 4 plan): `audit_event` is
  append-only for the service user; `daily_metric` is derived data that a
  rebuild replaces.
- **S3:** one JSON line per event under
  `raw-events/event_date=YYYY-MM-DD/tenant_hash=H/event_type=T/{eventId}.json`,
  so an Athena table can partition on all three. The tenant is hashed so that
  listings do not reveal tenant ids.

## Schema migrations

Flyway owns the schema. Outside Production the service applies pending
migrations at startup with the migration user. With the `production` profile it
only validates the schema, with its own user, and refuses to start if a
migration is missing, altered, or newer than the code: the release pipeline must
migrate first. The service user can read `flyway_schema_history` but not change
it.

## Running locally

`compose.local.yml` starts `analytics-audit` on port 8089 with
`analytics-microservice-db`, Kafka, and the S3Mock it shares with Expenses and
Waste, and creates the `vengaveci-raw-events` bucket. Set `ANALYTICS_DB_USER`
and `ANALYTICS_DB_PASSWORD` in `.env.local`. The web BFF proxies it under
`/api/analytics/`.

## Not done yet

- No route is in the API specification yet; all need the product owner's
  approval.
- Indicators by store, and inventory turnover, which needs the cost of goods
  sold.
- The QA bucket, Athena workgroup and table, database and workload (AM-84),
  and the owner dashboard on web and Android (AM-85).

## Swagger UI

`http://localhost:8089/swagger-ui.html` shows `contracts/openapi/analytics-audit.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Tests

Run `mvn -q verify` from the repository root with
`-pl services/analytics-audit -am`. The integration test starts Keycloak,
PostgreSQL, Kafka, and S3Mock with Testcontainers, so Docker must be running.
