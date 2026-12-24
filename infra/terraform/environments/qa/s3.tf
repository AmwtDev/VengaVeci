# The QA assets bucket is created by the Deploy QA workflow with the AWS CLI,
# next to the Terraform state bucket. The AWS Academy service control policy
# denies s3:GetBucketObjectLockConfiguration, which the AWS provider calls
# every time it reads an aws_s3_bucket, so Terraform cannot manage it here.
locals {
  qa_assets_bucket_name = "qa-vengaveci-assets-${var.account_id}"
}
