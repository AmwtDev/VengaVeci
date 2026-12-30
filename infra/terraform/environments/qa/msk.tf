# Amazon MSK, the event backbone between POS Sales and Inventory (AM-56, Sprint 3 section 4).
# Two brokers, one per private subnet. Clients inside EKS use the plaintext listener on 9092; the
# security group only admits the EKS cluster. Topics are not created by Terraform (the brokers are
# private): infra/kubernetes/qa/kafka-topics-job.yaml creates them from inside the cluster.

resource "aws_security_group" "msk" {
  count = var.enable_inventory_sales_data ? 1 : 0

  name        = "vengaveci-${var.environment}-msk"
  description = "Kafka access from the private EKS cluster only."
  vpc_id      = module.network.vpc_id

  ingress {
    description     = "Kafka plaintext traffic from EKS."
    from_port       = 9092
    to_port         = 9092
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  ingress {
    description     = "Kafka TLS traffic from EKS."
    from_port       = 9094
    to_port         = 9094
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  egress {
    description = "Broker replication and AWS service traffic."
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "vengaveci-${var.environment}-msk"
  }
}

resource "aws_msk_configuration" "events" {
  count = var.enable_inventory_sales_data ? 1 : 0

  name           = "vengaveci-${var.environment}-events"
  kafka_versions = [var.msk_kafka_version]

  # Topics are created explicitly by the topics job, never by a client by accident.
  server_properties = <<-PROPERTIES
    auto.create.topics.enable=false
    default.replication.factor=2
    min.insync.replicas=1
    num.partitions=3
  PROPERTIES
}

resource "aws_msk_cluster" "events" {
  count = var.enable_inventory_sales_data ? 1 : 0

  cluster_name           = "vengaveci-${var.environment}-events"
  kafka_version          = var.msk_kafka_version
  number_of_broker_nodes = 2

  broker_node_group_info {
    instance_type   = var.msk_broker_instance_type
    client_subnets  = module.network.private_subnet_ids
    security_groups = [aws_security_group.msk[0].id]

    storage_info {
      ebs_storage_info {
        volume_size = 10
      }
    }
  }

  configuration_info {
    arn      = aws_msk_configuration.events[0].arn
    revision = aws_msk_configuration.events[0].latest_revision
  }

  encryption_info {
    encryption_in_transit {
      client_broker = "TLS_PLAINTEXT"
      in_cluster    = true
    }
  }

  tags = {
    Name = "vengaveci-${var.environment}-events"
  }
}
