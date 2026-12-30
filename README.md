# VengaVeci

Multi-tenant SaaS for neighborhood stores in Quito, Ecuador.

## Repository layout

- `apps/`: web application, Android application, desktop package (Electron)
- `services/`: Java microservices (Spring Boot 4.1.x, Java 21)
- `auxiliary/`: auxiliary components (Reports Export Service)
- `packages/`: shared TypeScript packages
- `contracts/`: OpenAPI, AsyncAPI, JSON Schema
- `infra/`: Terraform (QA and Production) and Helm charts
- `automation/`: n8n workflows (no credentials)
- `scripts/`: developer scripts
- `docs/`: developer documentation

## Requirements

- Node.js 20 (see `.nvmrc`)
- Java 21 (see `.java-version`)
- Docker

## Configuration

The Java services (Identity and Tenants, Stores and Configuration, Visual
Catalog, Inventory and Stock Ledger, Expenses and Waste, Storefront and Orders, and Analytics and Audit) read database settings from `DB_URL`, `DB_USERNAME`, and
`DB_PASSWORD` environment variables. POS Sales and Promotion Rules use DynamoDB instead; see
`services/pos-sales/README.md` and `services/promotion-rules/README.md`. The AI Assistant uses MongoDB and
RabbitMQ (`MONGODB_URI`, `RABBITMQ_ADDRESSES`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`); see
`services/ai-assistant/README.md`. `EUREKA_SERVER_URL` can override the
service-registry endpoint. Config Server is not part of the QA runtime yet;
services do not make startup requests to `localhost:8888`. Keep credentials
outside the repository.

## Work rule

Every branch, commit, and pull request carries the Jira key (for example `AM-9`).

Documentation: Confluence space AM, *VengaVeci Documentation*.

## CI and QA promotion

GitHub Actions runs `.github/workflows/ci.yml` for pull requests and pushes to `dev` and `QA`. It runs the Maven unit, web-security, and Testcontainers persistence suites; builds the web application; validates the local Compose configuration; and builds the service images. A promotion from `dev` to `QA` should be a pull request so the same checks run before and after merge.

Merging a pull request into `QA` triggers `.github/workflows/deploy-qa.yml`, which provisions the QA network, EKS, RDS, private S3, ECR, internal ALB and API Gateway edge, then deploys Keycloak, Eureka, Identity Tenant, Store Config, and the web BFF. The cluster uses managed EC2 workers; Fargate is not configured. See [the Terraform environment guide](infra/terraform/README.md) for required GitHub environment variables/secrets, DNS, and deployment behavior. The QA branch is `QA`; the Terraform environment directory is lowercase `qa`.

After the first successful deploy, Deploy QA only does what changed since the last successful QA deploy, whose commit it keeps next to the Terraform state. A change in one microservice rebuilds and rolls out only that service; Terraform runs only when `infra/terraform` changes, and the database and Keycloak bootstrap jobs run only when their files change. Changes to the workflow itself, a missing record, or a manual run with **full** checked deploy everything. Each run's summary shows its plan.

Both QA workflows can also be started with a tag, which does not need them on `main`. A tag always acts on the head of the `QA` branch:

- `deploy-qa-*` deploys what changed since the last successful QA deploy; `deploy-qa-full-*` provisions and deploys everything.
- `destroy-qa-*` runs Destroy QA, which removes everything Terraform created for QA and keeps the state bucket.

```
git fetch origin QA
git tag deploy-qa-2026-12-28 origin/QA
git push origin deploy-qa-2026-12-28
```
