# QA deployment

The QA environment is provisioned by Terraform and deployed by GitHub Actions after a merge to `QA`.

## AWS resources

- A two-AZ VPC with public and private subnets and one NAT Gateway.
- Amazon EKS with a two-node managed EC2 node group using the AWS Academy `LabRole`.
- Private PostgreSQL RDS instances for Keycloak, Identity Tenant, and Store Config. RDS master credentials are managed by AWS Secrets Manager.
- ECR repositories for the web BFF, Identity Tenant, Store Config, Eureka service registry, Visual Catalog, Inventory and POS Sales images.
- A private PostgreSQL RDS instance (`db.t3.micro`) for Visual Catalog, always on. DEC-02 names Supabase as the catalog's PaaS; until a Supabase project exists for QA, the catalog uses RDS like the other services, and moving it only changes `DB_URL` and the credentials.
- A private, encrypted, versioned S3 bucket reserved for QA assets. S3 bucket names must be lowercase, so the configured name is normalized to `qa-vengaveci-assets-<account-id>`; it cannot be the mixed-case `QA-VengaVeci`.
- An internal Application Load Balancer in front of EKS NodePort services.
- An API Gateway HTTP API with a VPC Link to the internal ALB and a Regional custom domain using the issued ACM wildcard certificate.
- A Secrets Manager secret, `vengaveci/qa/app-credentials`, with credentials that Terraform generates: the Keycloak admin password, the `web` and `identity-tenant` client secrets, the Keycloak, Identity, Store, Visual Catalog and Inventory database role passwords, and the QA test login.
- A private, versioned S3 bucket for Terraform state: `vengaveci-qa-tfstate-<last 4 digits of the account>` (DEC-46). The workflow derives the name from the active AWS session and creates the bucket if it is missing.

The public hostname is `qa.vengaveci-qa.dns.army`. After the first successful apply, create a Dynv6 CNAME with name `qa` and data equal to the API Gateway regional domain target from the Terraform output. The ACM validation CNAME is a separate record and must remain in DNS.

## Inventory and POS Sales data (Sprint 3, AM-56)

These resources are behind the variable `enable_inventory_sales_data`, which is `false` by default, so a deployment does not create them until someone turns it on. MSK and Aurora are the most expensive resources in the account: check the AWS Academy credit balance first. Creating the MSK cluster takes about 20 to 30 minutes.

- An Aurora PostgreSQL cluster for Inventory and Stock Ledger with one writer (`inventory_db_instance_class`, default `db.t3.medium`), in the private application subnet group and security group. The master credentials are managed by Secrets Manager.
- The DynamoDB table `vengaveci-qa-pos-sales` (on demand) for POS Sales: one table with `PK`, `SK` and the sparse index `outbox-pending` (`GSI1PK`, `GSI1SK`), the same layout the service creates locally. Data Model section 3.5 keeps sales, idempotency records and outbox items in this single table, in place of the two tables (`sales`, `sales-idempotency`) listed in the Sprint 3 plan.
- An Amazon MSK cluster with two `kafka.t3.small` brokers (`msk_broker_instance_type`), Kafka `3.6.0`, in the private subnets. Only the EKS cluster security group can reach it, on 9092 (plaintext) and 9094 (TLS). Automatic topic creation is off.
- ECR repositories for `inventory-kardex` and `pos-sales` (always created; they cost nothing while empty).

Outputs: `inventory_database_endpoint`, `inventory_database_master_secret_arn`, `pos_sales_table_name` and `msk_bootstrap_brokers` (all `null` while the variable is off).

The brokers are private, so Terraform does not create topics. `infra/kubernetes/qa/kafka-topics-job.yaml` creates `sale.recorded.v1`, `sale.recorded.v1.dlq` and `stock.adjusted.v1` from inside EKS, reading `KAFKA_BOOTSTRAP_SERVERS` from the ConfigMap `qa-messaging-config`:

```bash
kubectl -n vengaveci-qa create configmap qa-messaging-config \
  --from-literal=KAFKA_BOOTSTRAP_SERVERS="$(terraform -chdir=infra/terraform/environments/qa output -raw msk_bootstrap_brokers)" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f infra/kubernetes/qa/kafka-topics-job.yaml
```

To turn these resources on, set the GitHub Actions **variable** `QA_ENABLE_INVENTORY_SALES` to `true` in the `qa` environment (Settings, Environments, qa, Variables) and run Deploy QA. Deploy QA passes it to Terraform as `enable_inventory_sales_data`. A run notices when the variable no longer matches what is deployed and then provisions and deploys everything. With the variable on, Deploy QA also creates the database roles for Inventory, writes `qa-messaging-config`, runs the topics job and rolls out Inventory and POS Sales (`infra/kubernetes/qa/workloads-inventory-sales.yaml`). Setting it back to `false` destroys Aurora, MSK and the sales table on the next run and removes the two workloads; the sales and stock data are lost. The Production root only has the network so far; these resources go there with the same settings after QA is verified.

## GitHub configuration

Create a GitHub Actions environment named `qa` with three Secrets, copied from AWS Academy Learner Lab (AWS Details, AWS CLI) for the current session:

- `AWS_ACCESS_KEY_ID`
- `AWS_SECRET_ACCESS_KEY`
- `AWS_SESSION_TOKEN`

The only optional environment Variable is `QA_ENABLE_INVENTORY_SALES` (see below). AWS Academy credentials are temporary; update these three secrets before each deployment when the lab session has expired. Never paste them into chat or commit them.

Everything else comes from Terraform or the AWS session:

| Value | Source |
| --- | --- |
| AWS region | Fixed to `us-east-1` in the workflow and Terraform |
| AWS account ID | `aws sts get-caller-identity` on the active session |
| Terraform state bucket | `vengaveci-qa-tfstate-<last 4 digits of the account>` |
| QA hostname | Terraform default `qa.vengaveci-qa.dns.army` |
| ACM certificate | Looked up by Terraform: the newest issued certificate for `*.vengaveci-qa.dns.army` in us-east-1 |
| Keycloak admin username, QA test username and email | Terraform variable defaults (`vengaveci-admin`, `qa.customer`, `qa.customer@vengaveci-qa.dns.army`) |
| Keycloak admin password, client secrets, database role passwords, QA test password | Generated by Terraform (`random_password`) and stored in Secrets Manager |

To sign in to QA as the test user, open the `vengaveci/qa/app-credentials` secret in the Secrets Manager console and read `QA_TEST_USER_PASSWORD`.

The generated values are also stored in the Terraform state. The state bucket is private, encrypted and versioned; keep read access to it limited to the people who run the deployment.

The secret is deleted without a recovery window on `terraform destroy`, so a later apply can create it again with the same name. If the certificate is issued for a different domain name, set `acm_certificate_domain`.

## Deployment behavior

- Pull requests targeting `QA` run CI and Terraform validation. They do not apply infrastructure.
- A merge to `QA` triggers Terraform apply, image builds and ECR pushes, workload rollout, and readiness checks.
- The workflow checks the AWS account and region before provisioning resources.
- EKS is private-only between deployments. The workflow temporarily enables the public API endpoint for its own runner IPv4 `/32`, deploys workloads, and closes public access in an unconditional cleanup step. It never opens the endpoint to `0.0.0.0/0` and does not require a fixed runner CIDR GitHub variable.
- If AWS Academy denies any EKS, RDS, API Gateway VPC Link, ECR, or Secrets Manager action, the workflow stops with the denied operation; the lab role may require additional permissions or quotas.
- The first deployment uses the existing EKS managed EC2 node group. Fargate is not provisioned; it is a separate compute profile and can be evaluated for background workers later.
- Visual Catalog always runs in QA; Inventory and POS Sales run only while `QA_ENABLE_INVENTORY_SALES` is `true`. None of them has a public route of its own: after signing in, the BFF proxies `/api/catalog/`, `/api/inventory/` and `/api/sales/` to them with the session's token, for example `https://qa.vengaveci-qa.dns.army/api/catalog/api/v1/catalog/templates`.
- The frontend and BFF are deployed together as the `web-bff` container because the current login flow needs server-side OAuth state and token handling. The private S3 bucket is reserved for future assets; it does not serve the web app or have application access configured yet.
- Database master credentials are fetched from AWS Secrets Manager into a temporary Kubernetes secret for the database-role bootstrap job, then deleted. The application pods only receive service and migration credentials.
- The application credentials are read from the `vengaveci/qa/app-credentials` secret during the deployment step, masked in the log, and written to the `qa-app-secrets` and `qa-db-app-passwords` Kubernetes secrets.

## Smoke tests, evidence, and rollback

After every rollout, `scripts/ci/qa-smoke.sh` checks the web page, the health of each service, the Keycloak issuer, and one complete sign-in and sign-out with the QA test user. If a check fails, the run fails and the release is not recorded.

Each Deploy QA run uploads the artifact `qa-deploy-evidence-<run>` with the commit, the image digests, the smoke test results, and who started it.

`scripts/ci/qa-release.sh` keeps the current and the previous release next to the Terraform state. The **Rollback QA** workflow redeploys the previous images by digest:

```bash
git fetch origin QA
git tag rollback-qa-2026-12-29 origin/QA
git push origin rollback-qa-2026-12-29
```

- After a failed deployment, it returns to the last release that passed its smoke tests. Otherwise, it returns to the release before the current one.
- It changes only the images. It does not undo Terraform, ConfigMaps, manifests, Keycloak settings, or database migrations. A migration must therefore stay compatible with the previous version of its service.
- It needs two recorded releases, or one recorded release and a failed deployment.
- Its artifact, `qa-rollback-evidence-<run>`, includes the time taken.
- The next Deploy QA deploys the head of `QA` again, so fix or revert the change first.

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

For manual runs the tfvars file only needs `account_id`; the other values have defaults.

Do not apply manually while the GitHub deployment workflow is running. The S3 lock file serializes Terraform state operations.
