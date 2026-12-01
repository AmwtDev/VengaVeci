variable "account_id" {
  description = "AWS account ID allowed for this QA plan."
  type        = string

  validation {
    condition     = var.account_id == "743284514140"
    error_message = "The QA Terraform root must use AWS account 743284514140."
  }
}

variable "region" {
  description = "AWS Academy region for QA."
  type        = string

  validation {
    condition     = var.region == "us-east-1"
    error_message = "VengaVeci QA must use us-east-1."
  }
}

variable "environment" {
  description = "Deployment environment."
  type        = string

  validation {
    condition     = var.environment == "qa"
    error_message = "This Terraform root only provisions the qa environment."
  }
}

variable "eks_role_name" {
  description = "Existing AWS Academy role used by the EKS control plane and nodes."
  type        = string
  default     = "LabRole"
}

variable "kubernetes_version" {
  description = "EKS Kubernetes version."
  type        = string
  default     = "1.36"
}

variable "node_instance_type" {
  description = "Instance type for the QA EKS managed node group."
  type        = string
  default     = "t3.medium"
}

variable "node_count" {
  description = "Fixed number of EKS worker nodes across two availability zones."
  type        = number
  default     = 2

  validation {
    condition     = var.node_count >= 2
    error_message = "QA needs at least two EKS nodes to span two availability zones."
  }
}

variable "eks_api_cidrs" {
  description = "Operator CIDRs allowed to reach the public EKS API endpoint."
  type        = list(string)

  validation {
    condition = length(var.eks_api_cidrs) > 0 && alltrue([
      for cidr in var.eks_api_cidrs : can(cidrhost(cidr, 0)) && cidr != "0.0.0.0/0"
    ])
    error_message = "Set valid, restricted IPv4 CIDRs; do not expose the EKS API to 0.0.0.0/0."
  }
}

variable "acm_certificate_arn" {
  description = "Existing us-east-1 ACM certificate ARN for the QA hostname."
  type        = string
}

variable "qa_hostname" {
  description = "QA hostname routed to the ALB by the external DNS owner."
  type        = string
}

variable "keycloak_node_port" {
  description = "NodePort exposed by the Keycloak service behind the ALB."
  type        = number
  default     = 32000

  validation {
    condition     = var.keycloak_node_port >= 30000 && var.keycloak_node_port <= 32767
    error_message = "keycloak_node_port must be in the Kubernetes NodePort range."
  }
}
