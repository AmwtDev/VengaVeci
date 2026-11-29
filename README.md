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
