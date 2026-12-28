# Aurora PostgreSQL for the Inventory and Stock Ledger service (AM-56, Sprint 3 section 4).
# It reuses the private application subnet group and security group, so only EKS can reach it.

resource "aws_rds_cluster" "inventory" {
  count = var.enable_inventory_sales_data ? 1 : 0

  cluster_identifier          = "vengaveci-${var.environment}-inventory"
  engine                      = "aurora-postgresql"
  database_name               = "inventory"
  master_username             = "inventory_admin"
  manage_master_user_password = true
  db_subnet_group_name        = aws_db_subnet_group.application.name
  vpc_security_group_ids      = [aws_security_group.application_database.id]
  storage_encrypted           = true
  backup_retention_period     = 1
  deletion_protection         = false
  skip_final_snapshot         = true

  tags = {
    Name = "vengaveci-${var.environment}-inventory"
  }
}

resource "aws_rds_cluster_instance" "inventory_writer" {
  count = var.enable_inventory_sales_data ? 1 : 0

  identifier                 = "vengaveci-${var.environment}-inventory-1"
  cluster_identifier         = aws_rds_cluster.inventory[0].id
  engine                     = aws_rds_cluster.inventory[0].engine
  engine_version             = aws_rds_cluster.inventory[0].engine_version
  instance_class             = var.inventory_db_instance_class
  db_subnet_group_name       = aws_db_subnet_group.application.name
  publicly_accessible        = false
  auto_minor_version_upgrade = true

  tags = {
    Name = "vengaveci-${var.environment}-inventory-1"
  }
}
