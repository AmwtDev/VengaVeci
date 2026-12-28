# The single POS Sales table (01 Data Model by Service, section 3.5; AM-56). Its keys and the sparse
# outbox-pending index must match services/pos-sales SalesTable: PK and SK for sales, idempotency
# records and outbox items, and GSI1PK and GSI1SK for the unpublished outbox entries the relay reads.

resource "aws_dynamodb_table" "pos_sales" {
  count = var.enable_inventory_sales_data ? 1 : 0

  name                        = "vengaveci-${var.environment}-pos-sales"
  billing_mode                = "PAY_PER_REQUEST"
  hash_key                    = "PK"
  range_key                   = "SK"
  deletion_protection_enabled = false

  attribute {
    name = "PK"
    type = "S"
  }

  attribute {
    name = "SK"
    type = "S"
  }

  attribute {
    name = "GSI1PK"
    type = "S"
  }

  attribute {
    name = "GSI1SK"
    type = "S"
  }

  global_secondary_index {
    name            = "outbox-pending"
    hash_key        = "GSI1PK"
    range_key       = "GSI1SK"
    projection_type = "ALL"
  }

  server_side_encryption {
    enabled = true
  }

  tags = {
    Name = "vengaveci-${var.environment}-pos-sales"
  }
}
