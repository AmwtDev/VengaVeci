resource "aws_security_group" "apigw_vpc_link" {
  name        = "vengaveci-${var.environment}-apigw-link"
  description = "Private API Gateway link to the internal application ALB."
  vpc_id      = module.network.vpc_id
  egress      = []

  tags = {
    Name = "vengaveci-${var.environment}-apigw-link"
  }
}

resource "aws_security_group" "alb" {
  name        = "vengaveci-${var.environment}-alb"
  description = "Internal application entry point reachable through API Gateway VPC Link."
  vpc_id      = module.network.vpc_id

  egress {
    description     = "Forward requests to the Keycloak NodePort."
    from_port       = var.keycloak_node_port
    to_port         = var.keycloak_node_port
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  egress {
    description     = "Forward requests to the web BFF NodePort."
    from_port       = var.web_node_port
    to_port         = var.web_node_port
    protocol        = "tcp"
    security_groups = [aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id]
  }

  tags = {
    Name     = "vengaveci-${var.environment}-alb"
    Hostname = var.qa_hostname
  }
}

resource "aws_vpc_security_group_egress_rule" "apigw_to_alb" {
  security_group_id            = aws_security_group.apigw_vpc_link.id
  referenced_security_group_id = aws_security_group.alb.id
  from_port                    = 80
  to_port                      = 80
  ip_protocol                  = "tcp"
  description                  = "Allow API Gateway VPC Link traffic to the internal ALB."
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_apigw" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.apigw_vpc_link.id
  from_port                    = 80
  to_port                      = 80
  ip_protocol                  = "tcp"
  description                  = "Allow API Gateway VPC Link traffic to the internal ALB."
}

resource "aws_lb" "application" {
  name                       = "vengaveci-${var.environment}"
  internal                   = true
  load_balancer_type         = "application"
  security_groups            = [aws_security_group.alb.id]
  subnets                    = module.network.private_subnet_ids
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

resource "aws_lb_target_group" "web" {
  name        = "vengaveci-${var.environment}-web"
  port        = var.web_node_port
  protocol    = "HTTP"
  target_type = "instance"
  vpc_id      = module.network.vpc_id

  health_check {
    enabled             = true
    path                = "/healthz"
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
  description                  = "Allow the internal ALB to reach the Keycloak NodePort."
}

resource "aws_vpc_security_group_ingress_rule" "web_nodeport_from_alb" {
  security_group_id            = aws_eks_cluster.qa.vpc_config[0].cluster_security_group_id
  referenced_security_group_id = aws_security_group.alb.id
  from_port                    = var.web_node_port
  to_port                      = var.web_node_port
  ip_protocol                  = "tcp"
  description                  = "Allow the internal ALB to reach the web BFF NodePort."
}

resource "aws_autoscaling_attachment" "keycloak_nodes" {
  autoscaling_group_name = aws_eks_node_group.qa.resources[0].autoscaling_groups[0].name
  lb_target_group_arn    = aws_lb_target_group.keycloak.arn
}

resource "aws_autoscaling_attachment" "web_nodes" {
  autoscaling_group_name = aws_eks_node_group.qa.resources[0].autoscaling_groups[0].name
  lb_target_group_arn    = aws_lb_target_group.web.arn
}

resource "aws_lb_listener" "application" {
  load_balancer_arn = aws_lb.application.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.web.arn
  }
}

resource "aws_lb_listener_rule" "keycloak" {
  listener_arn = aws_lb_listener.application.arn
  priority     = 10

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.keycloak.arn
  }

  condition {
    path_pattern {
      values = ["/realms/*", "/resources/*"]
    }
  }
}

resource "aws_apigatewayv2_vpc_link" "qa" {
  name               = "vengaveci-${var.environment}-link"
  subnet_ids         = module.network.private_subnet_ids
  security_group_ids = [aws_security_group.apigw_vpc_link.id]
}

resource "aws_apigatewayv2_api" "qa" {
  name          = "vengaveci-${var.environment}"
  protocol_type = "HTTP"
  description   = "Public HTTPS edge for the VengaVeci QA web application and APIs."
}

resource "aws_apigatewayv2_integration" "application" {
  api_id                 = aws_apigatewayv2_api.qa.id
  integration_type       = "HTTP_PROXY"
  integration_method     = "ANY"
  connection_type        = "VPC_LINK"
  connection_id          = aws_apigatewayv2_vpc_link.qa.id
  integration_uri        = aws_lb_listener.application.arn
  payload_format_version = "1.0"
  timeout_milliseconds   = 30000
}

resource "aws_apigatewayv2_route" "application" {
  api_id    = aws_apigatewayv2_api.qa.id
  route_key = "$default"
  target    = "integrations/${aws_apigatewayv2_integration.application.id}"
}

resource "aws_apigatewayv2_stage" "default" {
  api_id      = aws_apigatewayv2_api.qa.id
  name        = "$default"
  auto_deploy = true
}

resource "aws_apigatewayv2_domain_name" "qa" {
  domain_name = var.qa_hostname

  domain_name_configuration {
    certificate_arn = var.acm_certificate_arn
    endpoint_type   = "REGIONAL"
    security_policy = "TLS_1_2"
  }
}

resource "aws_apigatewayv2_api_mapping" "qa" {
  api_id      = aws_apigatewayv2_api.qa.id
  domain_name = aws_apigatewayv2_domain_name.qa.id
  stage       = aws_apigatewayv2_stage.default.id
}
