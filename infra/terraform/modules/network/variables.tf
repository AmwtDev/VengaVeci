variable "name" {
  description = "Prefix for network resources."
  type        = string
}

variable "vpc_cidr" {
  description = "Non-overlapping IPv4 CIDR block for this environment."
  type        = string
}

variable "az_count" {
  description = "Number of Availability Zones; at least two for the application environments."
  type        = number
  default     = 2

  validation {
    condition     = var.az_count >= 2
    error_message = "Use at least two Availability Zones."
  }
}

variable "single_nat_gateway" {
  description = "Use one NAT gateway to control QA cost. Production should use one per AZ."
  type        = bool
  default     = true
}

variable "tags" {
  description = "Environment and ownership tags."
  type        = map(string)
  default     = {}
}
