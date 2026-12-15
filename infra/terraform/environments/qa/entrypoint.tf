resource "aws_security_group" "alb" {
  name        = "vengaveci-${var.environment}-alb"
  description = "Public HTTPS entry point for VengaVeci QA."
  vpc_id      = module.network.vpc_id

  ingress {
    description = "HTTP redirects to HTTPS."
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "Public HTTPS."
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    description     = "Forward traffic to private EKS nodes."
    from_port       = var.keycloak_node_port
    to_port         = var.keycloak_node_port
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  tags = {
    Name     = "vengaveci-${var.environment}-alb"
    Hostname = var.qa_hostname
  }
}

resource "aws_lb" "public" {
  name                       = "vengaveci-${var.environment}"
  internal                   = false
  load_balancer_type         = "application"
  security_groups            = [aws_security_group.alb.id]
  subnets                    = module.network.public_subnet_ids
  drop_invalid_header_fields = true
  idle_timeout               = 60

  tags = {
    Name     = "vengaveci-${var.environment}"
    Hostname = var.qa_hostname
  }
}

resource "aws_lb_target_group" "keycloak" {
  name        = "vengaveci-${var.environment}-keycloak"
  port        = var.keycloak_node_port
  protocol    = "HTTP"
  target_type = "instance"
  vpc_id      = module.network.vpc_id

  health_check {
    enabled             = true
    path                = "/realms/vengaveci"
    port                = "traffic-port"
    protocol            = "HTTP"
    matcher             = "200-399"
    healthy_threshold   = 2
    unhealthy_threshold = 3
    interval            = 30
    timeout             = 5
  }
}

resource "aws_vpc_security_group_ingress_rule" "keycloak_nodeport_from_alb" {
  security_group_id            = aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id
  referenced_security_group_id = aws_security_group.alb.id
  from_port                    = var.keycloak_node_port
  to_port                      = var.keycloak_node_port
  ip_protocol                  = "tcp"
  description                  = "Allow the ALB to reach the Keycloak NodePort."
}

resource "aws_autoscaling_attachment" "eks_nodes" {
  autoscaling_group_name = aws_eks_node_group.qa.resources[0].autoscaling_groups[0].name
  lb_target_group_arn    = aws_lb_target_group.keycloak.arn
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.public.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"

    redirect {
      port        = "443"
      protocol    = "HTTPS"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.public.arn
  port              = 443
  protocol          = "HTTPS"
  ssl_policy        = "ELBSecurityPolicy-TLS13-1-2-2021-06"
  certificate_arn   = var.acm_certificate_arn

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.keycloak.arn
  }
}
