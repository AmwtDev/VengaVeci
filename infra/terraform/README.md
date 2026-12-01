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

1. Use an active AWS Academy Learner Lab session in `us-east-1` and select the `lab-qa` profile.
2. Bootstrap an encrypted, private, versioned S3 bucket for Terraform state. Keep state keys separate: `vengaveci/qa/terraform.tfstate` and `vengaveci/production/terraform.tfstate`. Enable S3 native state locking (`use_lockfile`) and block public access.
3. Configure temporary AWS Academy credentials in the shell only. Never commit credentials or state.
4. Check Academy quotas, available AZs and estimated cost before planning or applying. QA uses one NAT gateway to reduce cost; it is tagged `Cleanup=end-of-session`.
5. The QA EKS control plane and managed nodes reference the existing `LabRole`; Terraform does not create IAM roles. EKS API access must be restricted to the operator CIDRs in the local tfvars file.
6. The ALB uses the existing ACM certificate for `qa.testint.vengaveci.com`. The certificate must be `ISSUED`, and the DNS owner must point that hostname to the ALB before enabling login. Terraform does not manage external DNS.
7. RDS manages its master password in Secrets Manager. Never copy the generated password into Terraform variables, Kubernetes manifests, or logs.

## Format and validate

```powershell
Copy-Item infra/terraform/environments/qa-743284514140.tfvars.example infra/terraform/environments/qa-743284514140.tfvars
terraform -chdir=infra/terraform/environments/qa init -backend=false -input=false
terraform fmt -check -recursive infra/terraform
terraform -chdir=infra/terraform/environments/qa validate
```

## Plan with shared state

The S3 state bucket must already exist. From the repository root, create a local backend config from the example and replace the bucket name. The backend config is not committed.

```powershell
Copy-Item infra/terraform/environments/qa/backend.tf.example infra/terraform/environments/qa/backend.hcl
terraform -chdir=infra/terraform/environments/qa init -backend-config=backend.hcl -input=false
terraform -chdir=infra/terraform/environments/qa plan -var-file=../qa-743284514140.tfvars
```

The checked-in `.tfvars.example` contains placeholders only; the actual `.tfvars` is ignored by Git. For shared state, initialize with the encrypted S3 backend config instead of `-backend=false`. Review and approve the plan before any shared-account apply. Do not apply until the certificate is issued, DNS is ready, and the account, region, quota, budget and state bucket are confirmed.

## AM-25 remaining scope

This slice provisions QA networking, EKS, the public ALB, ECR for the two backend services, and a private PostgreSQL database for Keycloak. Keycloak, Config Server, Eureka, DNS records and observability are separate follow-up work. The DNS record remains owned externally; no Terraform apply has been run.
