terraform {
  required_version = ">= 1.10.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.80"
    }
  }

  backend "s3" {}
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = "VengaVeci"
      Environment = "production"
      ManagedBy   = "Terraform"
    }
  }
}

module "network" {
  source = "../../modules/network"

  name               = "vengaveci-production"
  vpc_cidr           = "10.60.0.0/16"
  az_count           = 2
  single_nat_gateway = false
  tags = {
    Environment = "production"
    Owner       = "VengaVeci"
  }
}
