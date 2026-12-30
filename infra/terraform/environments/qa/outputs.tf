output "vpc_id" {
  value       = module.network.vpc_id
  description = "QA VPC ID."
}

output "eks_cluster_name" {
  value       = aws_eks_cluster.qa.name
  description = "QA EKS cluster name."
}

output "eks_cluster_endpoint" {
  value       = aws_eks_cluster.qa.endpoint
  description = "Private and restricted public EKS API endpoint."
}

output "private_subnet_ids" {
  value       = module.network.private_subnet_ids
  description = "QA private subnet IDs."
}

output "api_gateway_domain_target" {
  value       = aws_apigatewayv2_domain_name.qa.domain_name_configuration[0].target_domain_name
  description = "Regional API Gateway target for the external QA DNS CNAME."
}

output "api_gateway_invoke_url" {
  value       = aws_apigatewayv2_api.qa.api_endpoint
  description = "Default API Gateway endpoint used for smoke tests before external DNS is updated."
}

output "qa_hostname" {
  value       = var.qa_hostname
  description = "Custom hostname used by the public API Gateway domain."
}

output "internal_alb_dns_name" {
  value       = aws_lb.application.dns_name
  description = "Private ALB DNS name used by API Gateway VPC Link."
}

output "qa_assets_bucket_name" {
  value       = local.qa_assets_bucket_name
  description = "Private S3 bucket for QA application assets."
}

output "ecr_repository_urls" {
  value       = { for name, repository in aws_ecr_repository.service : name => repository.repository_url }
  description = "ECR repositories for all QA workloads."
}

output "keycloak_database_endpoint" {
  value       = aws_db_instance.keycloak.address
  description = "Private PostgreSQL endpoint for Keycloak."
}

output "keycloak_database_secret_arn" {
  value       = aws_db_instance.keycloak.master_user_secret[0].secret_arn
  description = "AWS-managed Secrets Manager secret for the RDS master credentials."
}

output "identity_database_endpoint" {
  value       = aws_db_instance.identity.address
  description = "Private PostgreSQL endpoint for Identity Tenant."
}

output "identity_database_secret_arn" {
  value       = aws_db_instance.identity.master_user_secret[0].secret_arn
  description = "AWS-managed Secrets Manager secret for Identity migration credentials."
}

output "store_database_endpoint" {
  value       = aws_db_instance.store.address
  description = "Private PostgreSQL endpoint for Store Config."
}

output "store_database_secret_arn" {
  value       = aws_db_instance.store.master_user_secret[0].secret_arn
  description = "AWS-managed Secrets Manager secret for Store migration credentials."
}

output "app_secret_arn" {
  value       = aws_secretsmanager_secret.app.arn
  description = "Secrets Manager secret with the generated QA application, Keycloak and database role credentials."
}

output "keycloak_admin_username" {
  value       = var.keycloak_admin_username
  description = "Keycloak bootstrap administrator username."
}

output "qa_test_username" {
  value       = var.qa_test_username
  description = "Username of the QA customer login. Its password is in the app secret."
}

output "qa_test_email" {
  value       = var.qa_test_email
  description = "Email of the QA customer login."
}

output "inventory_database_endpoint" {
  value       = try(aws_rds_cluster.inventory[0].endpoint, null)
  description = "Writer endpoint of the Inventory Aurora cluster; null while enable_inventory_sales_data is false."
}

output "inventory_database_master_secret_arn" {
  value       = try(aws_rds_cluster.inventory[0].master_user_secret[0].secret_arn, null)
  description = "Secrets Manager ARN of the Inventory Aurora master credentials."
}

output "pos_sales_table_name" {
  value       = try(aws_dynamodb_table.pos_sales[0].name, null)
  description = "DynamoDB table for POS Sales (SALES_TABLE_NAME)."
}

output "msk_bootstrap_brokers" {
  value       = try(aws_msk_cluster.events[0].bootstrap_brokers, null)
  description = "Plaintext MSK bootstrap brokers for clients inside EKS (KAFKA_BOOTSTRAP_SERVERS)."
}

output "catalog_database_endpoint" {
  value       = aws_db_instance.catalog.address
  description = "Private endpoint of the Visual Catalog PostgreSQL instance."
}

output "catalog_database_secret_arn" {
  value       = aws_db_instance.catalog.master_user_secret[0].secret_arn
  description = "Secrets Manager ARN of the Visual Catalog database master credentials."
}

output "inventory_sales_enabled" {
  value       = var.enable_inventory_sales_data
  description = "Whether the Inventory and POS Sales data and messaging resources exist, so their workloads can be deployed."
}
