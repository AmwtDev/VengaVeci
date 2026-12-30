resource "aws_security_group" "keycloak_database" {
  name        = "vengaveci-${var.environment}-keycloak-db"
  description = "PostgreSQL access from the private EKS cluster only."
  vpc_id      = module.network.vpc_id

  ingress {
    description     = "Keycloak PostgreSQL traffic from EKS."
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  tags = {
    Name = "vengaveci-${var.environment}-keycloak-db"
  }
}

resource "aws_db_subnet_group" "keycloak" {
  name       = "vengaveci-${var.environment}-keycloak"
  subnet_ids = module.network.private_subnet_ids

  tags = {
    Name = "vengaveci-${var.environment}-keycloak"
  }
}

resource "aws_db_instance" "keycloak" {
  identifier                  = "vengaveci-${var.environment}-keycloak"
  engine                      = "postgres"
  instance_class              = "db.t3.micro"
  allocated_storage           = 20
  storage_type                = "gp3"
  db_name                     = "keycloak"
  username                    = "keycloak"
  manage_master_user_password = true
  db_subnet_group_name        = aws_db_subnet_group.keycloak.name
  vpc_security_group_ids      = [aws_security_group.keycloak_database.id]
  publicly_accessible         = false
  storage_encrypted           = true
  backup_retention_period     = 1
  auto_minor_version_upgrade  = true
  deletion_protection         = false
  skip_final_snapshot         = true
}

resource "aws_security_group" "application_database" {
  name        = "vengaveci-${var.environment}-application-db"
  description = "PostgreSQL access from the private EKS cluster."
  vpc_id      = module.network.vpc_id

  ingress {
    description     = "PostgreSQL traffic from EKS nodes and pods."
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  tags = {
    Name = "vengaveci-${var.environment}-application-db"
  }
}

resource "aws_db_subnet_group" "application" {
  name       = "vengaveci-${var.environment}-application"
  subnet_ids = module.network.private_subnet_ids

  tags = {
    Name = "vengaveci-${var.environment}-application"
  }
}

resource "aws_db_instance" "identity" {
  identifier                  = "vengaveci-${var.environment}-identity"
  engine                      = "postgres"
  instance_class              = "db.t3.micro"
  allocated_storage           = 20
  storage_type                = "gp3"
  db_name                     = "identity_db"
  username                    = "identity_admin"
  manage_master_user_password = true
  db_subnet_group_name        = aws_db_subnet_group.application.name
  vpc_security_group_ids      = [aws_security_group.application_database.id]
  publicly_accessible         = false
  storage_encrypted           = true
  backup_retention_period     = 1
  auto_minor_version_upgrade  = true
  deletion_protection         = false
  skip_final_snapshot         = true

  tags = {
    Name = "vengaveci-${var.environment}-identity"
  }
}

resource "aws_db_instance" "store" {
  identifier                  = "vengaveci-${var.environment}-store"
  engine                      = "postgres"
  instance_class              = "db.t3.micro"
  allocated_storage           = 20
  storage_type                = "gp3"
  db_name                     = "store"
  username                    = "store_admin"
  manage_master_user_password = true
  db_subnet_group_name        = aws_db_subnet_group.application.name
  vpc_security_group_ids      = [aws_security_group.application_database.id]
  publicly_accessible         = false
  storage_encrypted           = true
  backup_retention_period     = 1
  auto_minor_version_upgrade  = true
  deletion_protection         = false
  skip_final_snapshot         = true

  tags = {
    Name = "vengaveci-${var.environment}-store"
  }
}

# Visual Catalog (AM-40, AM-41). DEC-02 names Supabase as the catalog's PaaS; until a Supabase
# project exists for QA, the catalog uses a small RDS PostgreSQL instance like the other
# services. Moving to Supabase only changes DB_URL and the credentials.
resource "aws_db_instance" "catalog" {
  identifier                  = "vengaveci-${var.environment}-catalog"
  engine                      = "postgres"
  instance_class              = "db.t3.micro"
  allocated_storage           = 20
  storage_type                = "gp3"
  db_name                     = "catalog"
  username                    = "catalog_admin"
  manage_master_user_password = true
  db_subnet_group_name        = aws_db_subnet_group.application.name
  vpc_security_group_ids      = [aws_security_group.application_database.id]
  publicly_accessible         = false
  storage_encrypted           = true
  backup_retention_period     = 1
  auto_minor_version_upgrade  = true
  deletion_protection         = false
  skip_final_snapshot         = true

  tags = {
    Name = "vengaveci-${var.environment}-catalog"
  }
}
