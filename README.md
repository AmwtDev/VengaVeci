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

Both services read database settings from `DB_URL`, `DB_USERNAME`, and
`DB_PASSWORD` environment variables. `CONFIG_SERVER_URL` and
`EUREKA_SERVER_URL` can override the local service defaults. Keep credentials
outside the repository.

## Work rule

Every branch, commit, and pull request carries the Jira key (for example `AM-9`).

Documentation: Confluence space AM, *VengaVeci Documentation*.

## Branch, QA, and cloud deployment flow

`feature/AM-xxx` → pull request → `dev` (integration) → promotion pull request → `QA` (AWS deployment and testing) → later approved release/tag → Production. `dev` is a Git branch, not an AWS environment. A merge to `QA` should trigger the protected deployment after Terraform and release automation are implemented.

The current `.github/workflows/ci.yml` runs on pull requests and pushes to `dev` and `QA`. It verifies the web build and BFF syntax, JSON configuration, Maven unit and Testcontainers persistence suites, Compose configuration, and Identity/Stores container image builds. It does not deploy to AWS or run post-deployment end-to-end tests. The QA Terraform directory is a placeholder and there are no Terraform modules or cloud deployment workflow yet. QA deployment therefore remains future work tracked in Jira AM-25 and AM-26.

For QA, the intended gate includes unit, integration/persistence, contract, API functional, post-deployment smoke, and role/tenant authorization tests. End-to-end customer and owner journeys should be added as those flows move beyond mock screens. Report only implemented test suites as passing.

## Local frontend container

Docker Compose currently defines Keycloak, databases, Identity and Stores microservices, and optional n8n/Mailpit. It does not define a frontend container. The React/Vite frontend runs on the host with `npm run dev --workspace apps/web` at port 5173, and its Node BFF runs separately with `npm run dev:bff --workspace apps/web` at port 5174. Thus the frontend is usable locally but will not appear in Docker Desktop. See [`apps/web/README.md`](apps/web/README.md) for the complete start sequence.
