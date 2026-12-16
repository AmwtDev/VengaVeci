# QA deployment

The QA environment is provisioned by Terraform and deployed by GitHub Actions after a merge to `QA`.

## AWS resources

- A two-AZ VPC with public and private subnets and one NAT Gateway.
- Amazon EKS with a two-node managed EC2 node group using the AWS Academy `LabRole`.
- Private PostgreSQL RDS instances for Keycloak, Identity Tenant, and Store Config. RDS master credentials are managed by AWS Secrets Manager.
- ECR repositories for the web BFF, Identity Tenant, Store Config, and Eureka service registry images.
- A private, encrypted, versioned S3 bucket reserved for QA assets. S3 bucket names must be lowercase, so the configured name is normalized to `qa-vengaveci-assets-<account-id>`; it cannot be the mixed-case `QA-VengaVeci`.
- An internal Application Load Balancer in front of EKS NodePort services.
- An API Gateway HTTP API with a VPC Link to the internal ALB and a Regional custom domain using the issued ACM wildcard certificate.
- A private, versioned S3 bucket for Terraform state: `vengaveci-qa-tfstate-4140`.

The public hostname is `qa.vengaveci-qa.dns.army`. After the first successful apply, create a Dynv6 CNAME with name `qa` and data equal to the API Gateway regional domain target from the Terraform output. The ACM validation CNAME is a separate record and must remain in DNS.

## GitHub configuration

Create a GitHub Actions environment named `qa` and configure these Secrets:

- `AWS_ACCESS_KEY_ID`
- `AWS_SECRET_ACCESS_KEY`
- `AWS_SESSION_TOKEN`
- `QA_KEYCLOAK_ADMIN_USERNAME`
- `QA_KEYCLOAK_ADMIN_PASSWORD`
- `QA_WEB_CLIENT_SECRET`
- `QA_IDENTITY_CLIENT_SECRET`
- `QA_KEYCLOAK_DB_PASSWORD`
- `QA_IDENTITY_DB_PASSWORD`
- `QA_IDENTITY_MIGRATION_PASSWORD`
- `QA_STORE_DB_PASSWORD`
- `QA_STORE_MIGRATION_PASSWORD`
- `QA_TEST_USER_PASSWORD`

Configure these environment Variables:

- `AWS_ACCOUNT_ID`: the 12-digit account ID shown for the active Academy lab session
- `AWS_REGION`: `us-east-1`
- `TF_STATE_BUCKET`: a globally unique lowercase S3 bucket name for the Terraform state
- `QA_HOSTNAME`: `qa.vengaveci-qa.dns.army`
- `ACM_CERTIFICATE_ARN`: the issued ACM certificate ARN from `us-east-1`
- `QA_TEST_USERNAME`: the non-secret QA login username
- `QA_TEST_EMAIL`: the non-secret QA login email

Use strong, unique values for the app secrets. Do not paste them into chat, commit them, or put them in Terraform files. AWS Academy credentials are temporary; update the GitHub secrets before each deployment when the current lab session expires.

## Deployment behavior

- Pull requests targeting `QA` run CI and Terraform validation. They do not apply infrastructure.
- A merge to `QA` triggers Terraform apply, image builds and ECR pushes, workload rollout, and readiness checks.
- The workflow checks the AWS account and region before provisioning resources.
- EKS is private-only between deployments. The workflow temporarily enables the public API endpoint for its own runner IPv4 `/32`, deploys workloads, and closes public access in an unconditional cleanup step. It never opens the endpoint to `0.0.0.0/0` and does not require a fixed runner CIDR GitHub variable.
- If AWS Academy denies any EKS, RDS, API Gateway VPC Link, ECR, or Secrets Manager action, the workflow stops with the denied operation; the lab role may require additional permissions or quotas.
- The first deployment uses the existing EKS managed EC2 node group. Fargate is not provisioned; it is a separate compute profile and can be evaluated for background workers later.
- The frontend and BFF are deployed together as the `web-bff` container because the current login flow needs server-side OAuth state and token handling. The private S3 bucket is reserved for future assets; it does not serve the web app or have application access configured yet.
- Database master credentials are fetched from AWS Secrets Manager into a temporary Kubernetes secret for the database-role bootstrap job, then deleted. The application pods only receive service and migration credentials.

## Login flow

Keycloak imports the QA realm from the checked-in, secret-free realm export. The deployment step configures the `web` client as a confidential BFF client with the QA redirect URI, configures the `identity-tenant` service client, disables public registration, and provisions a non-privileged QA customer login. The browser uses `https://qa.vengaveci-qa.dns.army`; server-to-server traffic uses Kubernetes service DNS.

The BFF currently keeps sessions in memory. QA therefore runs one web replica, and a BFF restart ends active browser sessions. Add a shared session store before scaling the web deployment horizontally.

## Manual Terraform commands

The S3 state bucket must exist before `terraform init`. It should have public access blocked, default encryption enabled, versioning enabled, and state-lock permissions for the GitHub Actions identity.

```powershell
Copy-Item infra/terraform/environments/qa/backend.tf.example infra/terraform/environments/qa/backend.hcl
terraform -chdir=infra/terraform/environments/qa init -backend-config=backend.hcl -input=false
terraform -chdir=infra/terraform/environments/qa plan -var-file=../qa-743284514140.tfvars
```

Do not apply manually while the GitHub deployment workflow is running. The S3 lock file serializes Terraform state operations.
