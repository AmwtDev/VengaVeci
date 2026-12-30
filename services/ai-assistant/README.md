# AI Assistant

Sprint 6 microservice (AM-87, epic AM-86). It turns a spoilage risk from Inventory into a rescue basket
recommendation that the store owner can review. A recommendation is only a suggestion: the owner approves the
promotion in Promotion Rules, and its `PromotionApproved.v1` event marks the recommendation `ACCEPTED`.

## Flow

1. Inventory publishes `StockRiskDetected.v1` on `stock.risk-detected.v1` (AM-74).
2. The service queues one job per event on the RabbitMQ queue `recommendation.generate`. A redelivered event
   queues nothing.
3. A worker takes the job, works out the cost of the lot at risk and the minimum price (cost plus the minimum
   margin, BR-02), asks the recommendation model, checks its answer and stores one recommendation per event in
   MongoDB (`recommendations`).
4. The worker puts a `RECOMMENDATION_READY` message on `owner.notify` for n8n, once.
5. `PromotionApproved.v1` on `promotion.approved.v1` marks the lot's pending recommendations `ACCEPTED`.

A malformed Kafka event goes to `{topic}.dlq` at once. A job that cannot be read, or that fails
`ASSISTANT_WORKER_ATTEMPTS` times, goes to `recommendation.generate.dlq`.

## The model and its checks

No language model provider is connected yet (AM-88). The default model is a rule-based one that proposes the
whole lot at risk at the suggested price, valid for up to 24 hours, so every recommendation today has
`source = RULES`.

The model port is ready for a provider. Every model answer:

- runs with a timeout (`ASSISTANT_MODEL_TIMEOUT`, 10 s) behind a circuit breaker;
- must be a single JSON object that matches `src/main/resources/prompts/rescue-basket-proposal.schema.json`;
- must pass the guardrails: only the lot's product, no more than the quantity at risk, a price at or above the
  minimum, a validity between 1 hour and the lot's expiry (at most `ASSISTANT_MAX_VALID_HOURS`), and short texts
  with no links, contact data or instructions.

When any of these fails, the rules propose the basket instead, and the recommendation keeps `fallbackReason`
(`MODEL_TIMEOUT`, `CIRCUIT_OPEN`, `MODEL_ERROR`, `SCHEMA_INVALID` or `GUARDRAIL_REJECTED`) and the broken rules
in `modelViolations`. The prompt (`prompts/rescue-basket.v1.md`) gets only the product, quantities, prices and
days to expiry, never the tenant, and its version and SHA-256 are stored with each recommendation.

## API

Only `OWNER`, and always the tenant of the verified `tenant_id` claim (AR-02, NFR-05). The contract is
`contracts/openapi/ai-assistant.yaml`.

| Route | What it does |
| --- | --- |
| `GET /api/v1/recommendations?status=&cursor=&limit=` | The tenant's recommendations, newest first (API specification 3.4) |
| `GET /api/v1/recommendations/{id}` | One recommendation (proposed) |
| `POST /api/v1/recommendations/{id}/dismissal` | Dismiss one that is waiting for review (proposed) |

A `PENDING_REVIEW` recommendation past its `validUntil` reads as `EXPIRED`.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `MONGODB_URI` | required | MongoDB connection, database `assistant` |
| `RABBITMQ_ADDRESSES`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | required | RabbitMQ |
| `KAFKA_BOOTSTRAP_SERVERS` | required | Kafka |
| `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_JWK_SET_URI` | required | Token validation |
| `PROMOTIONS_MINIMUM_MARGIN_RATE` | `0.10` | Minimum margin over cost; the same placeholder as Promotion Rules |
| `ASSISTANT_MAX_VALID_HOURS` | `72` | Longest validity a recommendation may propose |
| `ASSISTANT_MODEL_TIMEOUT` | `10s` | Time limit for one model answer |
| `ASSISTANT_WORKER_ATTEMPTS`, `ASSISTANT_WORKER_BACKOFF` | `3`, `500ms` | Retries of a job before its dead-letter queue |

Locally, `compose.local.yml` starts `assistant-mongo` and `assistant-rabbitmq` (management UI on
`http://127.0.0.1:15672`) with the credentials `ASSISTANT_MONGO_*` and `ASSISTANT_RABBITMQ_*` from `.env.local`.
The service listens on port 8090, and the web BFF proxies it under `/api/assistant/`.

## Swagger UI

`http://localhost:8090/swagger-ui.html` shows `contracts/openapi/ai-assistant.yaml`, the contract the code is tested
against, copied into the jar at build time. "Authorize" takes a Keycloak access token. The page and the contract
need no token; set `SWAGGER_UI_ENABLED=false` to turn both off, as Production should.

## Tests

```bash
mvn -B -pl services/ai-assistant -am verify
```

`AssistantIntegrationTests` runs the whole flow with Keycloak, MongoDB, RabbitMQ and Kafka in Testcontainers,
including tenant isolation, dead letters and the accepted promotion.

## Not yet

- A language model provider adapter (AM-88).
- Embeddings, the n8n workflow on `owner.notify`, Terraform and the QA deploy (AM-89).
- The owner's recommendations screen (AM-90).
