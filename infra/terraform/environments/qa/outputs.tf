output "vpc_id" {
  value       = module.network.vpc_id
  description = "QA VPC ID."
}

output "private_subnet_ids" {
  value       = module.network.private_subnet_ids
  description = "QA private subnet IDs."
}
