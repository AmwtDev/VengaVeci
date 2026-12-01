output "vpc_id" {
  value       = module.network.vpc_id
  description = "Production VPC ID."
}

output "private_subnet_ids" {
  value       = module.network.private_subnet_ids
  description = "Production private subnet IDs."
}
