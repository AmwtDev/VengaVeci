resource "aws_ecr_repository" "service" {
  for_each = toset(["identity-tenant", "store-config", "service-registry", "web-bff", "visual-catalog", "inventory-kardex", "pos-sales"])

  name                 = "vengaveci-${var.environment}-${each.key}"
  image_tag_mutability = "IMMUTABLE"
  # Lets the Destroy QA workflow remove repositories that still hold images.
  force_delete = true

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }

  tags = {
    Name = "vengaveci-${var.environment}-${each.key}"
  }
}

resource "aws_ecr_lifecycle_policy" "service" {
  for_each = aws_ecr_repository.service

  repository = each.value.name
  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images after seven days."
        selection = {
          tagStatus   = "untagged"
          countType   = "sinceImagePushed"
          countUnit   = "days"
          countNumber = 7
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}
