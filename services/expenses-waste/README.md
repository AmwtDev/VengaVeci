# Expenses and Waste Service

The service records a store's operating expenses and its waste (*merma*):
products written off because they expired, broke or spoiled (Sprint 4,
epic AM-63). Each waste record publishes `WasteRecorded.v1`, so Inventory can
lower the stock. The contract is `contracts/openapi/expenses-waste.yaml`.

## API

| Method | Path | Roles | Purpose |
| --- | --- | --- | --- |
| `POST` | `/api/v1/expenses` | OWNER | Record an expense (AM-65) |
| `GET` | `/api/v1/expenses?from=&to=&category=&limit=&cursor=` | OWNER | Expenses newest first, with `totalCents` for the whole filter |
| `GET` | `/api/v1/expenses/{expenseId}` | OWNER | One expense |
| `POST` | `/api/v1/waste` | OWNER, CASHIER | Record waste with one or more items (AM-66) |
| `GET` | `/api/v1/waste?from=&to=&limit=&cursor=` | OWNER, CASHIER | Waste records newest first |
| `GET` | `/api/v1/waste/{wasteId}` | OWNER, CASHIER | One waste record |
| `POST` | `/api/v1/waste/{wasteId}/evidence` | OWNER, CASHIER | Get a 5-minute URL to upload a photograph (AM-68) |
| `POST` | `/api/v1/waste/{wasteId}/evidence/{evidenceId}/confirmation` | OWNER, CASHIER | Check the stored file and accept it |
| `GET` | `/api/v1/waste/{wasteId}/evidence` | OWNER, CASHIER | Photographs, with 5-minute download URLs |

None of these routes is in *02 Synchronous API Specification* yet; they are
proposed by AM-65, AM-66 and AM-68 and need product owner approval. Expenses are the
store's private costs, so only the owner sees them. The cashier records waste
because damaged or expired products turn up at the counter.

## Rules

- Money is integer cents, from 1 to 1,000,000,000. Expense categories:
  `RENT`, `UTILITIES`, `SUPPLIES`, `TRANSPORT`, `SALARIES`, `MAINTENANCE`,
  `TAXES`, `OTHER`; `OTHER` needs a description.
- `expenseDate` and the `from` and `to` filters are calendar days in
  America/Guayaquil; an expense date cannot be in the future.
- A waste record has 1 to 100 items. Each item has a product, a quantity
  above zero with up to three decimals and at most 1,000,000, and a reason:
  `EXPIRED`, `DAMAGED`, `SPOILED`, `OTHER`.
- `occurredAt` defaults to now and can be at most 5 minutes in the future.
- Expenses, waste records and their items are append-only: the service
  database user can insert and read them, never update or delete them.
- `Idempotency-Key` (optional, scoped to the tenant): the same key with the
  same body returns the first record with `Idempotent-Replayed: true`; with a
  different body it returns 409 `IDEMPOTENCY_KEY_REUSED`.
- Lists page with an opaque `cursor`; `nextCursor` is null on the last page.
  Another tenant's record returns 404, the same as a missing one.

## Events

Each waste record writes one `WasteRecorded.v1` envelope (Event Catalog
format) to `waste_outbox` in the same transaction (ADR-005). A relay publishes
pending rows every second to the Kafka topic `waste.recorded.v1`, keyed by
tenant, and marks each row once Kafka acknowledges it. Pending rows are read
with `FOR UPDATE SKIP LOCKED`, so two replicas never publish the same row in
one run. Delivery is at least once; consumers deduplicate by `eventId`. Waste
keeps being recorded while Kafka is down. `WASTE_OUTBOX_RELAY_ENABLED=false`
turns the relay off.

Inventory does not consume this event yet (AM-67).

## Evidence photographs

Photographs live in a private S3 bucket under the key
`evidence/{tenantId}/{wasteId}/{random UUID}`; the service never streams the
file itself. The flow is:

1. The client asks for an upload with the content type and size. The service
   checks that the waste record belongs to the caller's tenant, that the type
   is JPEG, PNG or WebP, that the size is at most 10 MB and that the record has
   fewer than 5 photographs, then stores a `PENDING_UPLOAD` row and returns a
   presigned `PUT` URL that expires in 5 minutes (`waste.evidence.url-ttl`).
2. The client uploads the file with the returned `Content-Type` header.
3. The client calls the confirmation route. The service reads the object's
   size and type from S3; a missing file gives 409 `EVIDENCE_NOT_UPLOADED`,
   and a file that is too large or of another type is deleted and gives 422
   `EVIDENCE_REJECTED`. Otherwise the row becomes `UPLOADED`.
4. Lists give uploaded photographs a presigned `GET` URL that expires in 5
   minutes, so links never outlive a session.

## Tenant isolation

`CallerTenantResolver` reads the tenant only from the verified `tenant_id`
claim; a `tenantId` in a body is ignored. Every query filters by tenant. A
token without `tenant_id` receives 403 on every route, and a malformed one 401.
Role rules live in `WasteAccessPolicy`, which denies anything it does not list.

## Configuration

Supply `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `KEYCLOAK_ISSUER_URI`,
`KEYCLOAK_JWK_SET_URI`, `KAFKA_BOOTSTRAP_SERVERS`, and `EUREKA_SERVER_URL`.
Evidence uses `WASTE_EVIDENCE_BUCKET` and `AWS_REGION`, with credentials from
the default AWS chain (the pod's role in QA). `S3_ENDPOINT` and
`S3_PUBLIC_ENDPOINT` are set only for S3Mock, and
`WASTE_EVIDENCE_CREATE_BUCKET=true` creates the bucket at startup there.
Locally, `compose.local.yml` starts `waste-microservice-db` with
`WASTE_DB_USER` and `WASTE_DB_PASSWORD` from `.env.local`, and the web BFF
proxies `/api/waste/` to the service. The default port is 8086.
`waste-evidence-s3` runs S3Mock on `127.0.0.1:9090` so browsers can use the
presigned URLs. The QA
deployment of this service is not configured yet (AM-69).

## Swagger UI

`http://localhost:8086/swagger-ui.html` shows `contracts/openapi/expenses-waste.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Verification

Run `mvn -q verify` from the repository root with `-pl services/expenses-waste -am`.
Integration tests need Docker: PostgreSQL 16, Kafka 3.8 and Keycloak 24.0.5 with the
read-only realm export at `../../infra/keycloak/realm-export.json`.

Flyway owns the schema: `V1` the tables and outbox, `V2` the service-user
grants, `V3` the read-only schema history. Keep applied migrations immutable.
Outside Production the service applies pending migrations at startup with the
migration user. With the `production` profile it only validates the schema, with
its own user, and refuses to start if a migration is missing, altered, or newer
than the code: the release pipeline must migrate first. Security and error-response classes
are copied from the other services; extracting them to a shared module is
tracked as technical debt (OPEN-19).
