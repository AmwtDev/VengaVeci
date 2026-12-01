data "aws_iam_role" "lab" {
  name = var.eks_role_name
}

resource "aws_eks_cluster" "qa" {
  name     = "vengaveci-${var.environment}"
  role_arn = data.aws_iam_role.lab.arn
  version  = var.kubernetes_version

  access_config {
    authentication_mode                         = "API_AND_CONFIG_MAP"
    bootstrap_cluster_creator_admin_permissions = true
  }

  vpc_config {
    subnet_ids              = module.network.private_subnet_ids
    endpoint_private_access = true
    endpoint_public_access  = true
    public_access_cidrs     = var.eks_api_cidrs
  }

  depends_on = [module.network]
}

resource "aws_eks_node_group" "qa" {
  cluster_name    = aws_eks_cluster.qa.name
  node_group_name = "vengaveci-${var.environment}-workers"
  node_role_arn   = data.aws_iam_role.lab.arn
  subnet_ids      = module.network.private_subnet_ids
  capacity_type   = "ON_DEMAND"
  instance_types  = [var.node_instance_type]
  disk_size       = 20

  scaling_config {
    desired_size = var.node_count
    min_size     = var.node_count
    max_size     = var.node_count
  }

  update_config {
    max_unavailable = 1
  }
}
