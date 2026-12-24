terraform {
  required_version = ">= 1.10.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.80"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }

  backend "s3" {}
}

provider "aws" {
  region              = var.region
  allowed_account_ids = [var.account_id]

  default_tags {
    tags = {
      Project     = "VengaVeci"
      Environment = var.environment
      ManagedBy   = "Terraform"
    }
  }
}

module "network" {
  source = "../../modules/network"

  name               = "vengaveci-${var.environment}"
  vpc_cidr           = "10.40.0.0/16"
  az_count           = 2
  single_nat_gateway = true
  tags = {
    Environment = var.environment
    Owner       = "VengaVeci"
  }
}
