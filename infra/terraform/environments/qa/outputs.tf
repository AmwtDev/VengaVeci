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

output "alb_dns_name" {
  value       = aws_lb.public.dns_name
  description = "ALB DNS name for the external QA DNS owner."
}

output "qa_hostname" {
  value       = var.qa_hostname
  description = "Custom hostname that must resolve to the ALB before login is enabled."
}

output "ecr_repository_urls" {
  value       = { for name, repository in aws_ecr_repository.service : name => repository.repository_url }
  description = "ECR repositories for the backend services."
}

output "keycloak_database_endpoint" {
  value       = aws_db_instance.keycloak.address
  description = "Private PostgreSQL endpoint for Keycloak."
}

output "keycloak_database_secret_arn" {
  value       = aws_db_instance.keycloak.master_user_secret[0].secret_arn
  description = "AWS-managed Secrets Manager secret for the RDS master credentials."
}
