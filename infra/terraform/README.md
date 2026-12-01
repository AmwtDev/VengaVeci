# Terraform environments

Sprint 1 flow is `dev` (Git integration) → promotion PR → `QA` (AWS test environment). This folder contains the first AM-25 Terraform slice: isolated QA and Production roots that compose a reusable VPC module. No cloud resource has been applied.

## Layout

```text
infra/terraform/
├── environments/
│   ├── qa/
│   └── production/
└── modules/network/
```

## Prerequisites

1. Use an active AWS Academy Learner Lab session in an allowed region (currently documented as `us-east-1` or `us-west-2`).
2. Bootstrap an encrypted, private, versioned S3 bucket for Terraform state. Keep state keys separate: `vengaveci/qa/terraform.tfstate` and `vengaveci/production/terraform.tfstate`. Enable S3 native state locking (`use_lockfile`) and block public access.
3. Configure temporary AWS Academy credentials in the shell only. Never commit credentials or state.
4. Check Academy quotas, available AZs and estimated cost before planning or applying. QA uses one NAT gateway to reduce cost; Production uses one per AZ for egress availability.

## Initialize and plan

From the repository root, create a local backend config file from the corresponding example, replacing the bucket name and region. The local backend config is not committed.

```powershell
Copy-Item infra/terraform/environments/qa/backend.hcl.example infra/terraform/environments/qa/backend.hcl
terraform -chdir=infra/terraform/environments/qa init -backend-config=backend.hcl
terraform -chdir=infra/terraform/environments/qa fmt -check -recursive
terraform -chdir=infra/terraform/environments/qa validate
terraform -chdir=infra/terraform/environments/qa plan
```

Review and approve the plan before any shared-account apply. Repeat with the Production root only after QA is accepted. Do not apply until the account, region, quota, budget and state bucket are confirmed.

## AM-25 remaining scope

This first slice establishes environment isolation and VPC networking. EKS, ECR, per-service RDS, Secrets Manager, platform workloads (Keycloak, Config Server, Eureka), DNS, and observability remain to be added and validated against AWS Academy quotas before AM-25 can be completed. Domain names and Route 53 zone IDs are not yet available in Jira or the repository.
