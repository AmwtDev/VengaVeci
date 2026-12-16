locals {
  qa_assets_bucket_name = "qa-vengaveci-assets-${var.account_id}"
}

resource "aws_s3_bucket" "qa_assets" {
  bucket = local.qa_assets_bucket_name

  tags = {
    Name      = local.qa_assets_bucket_name
    Component = "application-assets"
  }
}

resource "aws_s3_bucket_public_access_block" "qa_assets" {
  bucket                  = aws_s3_bucket.qa_assets.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "qa_assets" {
  bucket = aws_s3_bucket.qa_assets.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_versioning" "qa_assets" {
  bucket = aws_s3_bucket.qa_assets.id

  versioning_configuration {
    status = "Enabled"
  }
}
