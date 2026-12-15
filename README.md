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

## CI and QA promotion

GitHub Actions runs `.github/workflows/ci.yml` for pull requests and pushes to `dev` and `QA`. It runs the Maven unit, web-security, and Testcontainers persistence suites; builds the web application; validates the local Compose configuration; and builds the Identity and Stores container images. A promotion from `dev` to `QA` should be a pull request so the same checks run before and after merge.

The QA Terraform root currently provisions the network, EKS cluster and node group, public ALB, ECR repositories for Identity and Stores, and a private PostgreSQL database for Keycloak. It does not yet install Keycloak or deploy the two microservices into EKS, and CI does not apply Terraform. See [the Terraform environment guide](infra/terraform/README.md) for the current scope and prerequisites. The QA branch is `QA`; the Terraform environment directory is lowercase `qa`.
