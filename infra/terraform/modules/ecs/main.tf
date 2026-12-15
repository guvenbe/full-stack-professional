# -----------------------------------------------------------------------------
# ECS module - containers for the two Spring Boot services
#
#   ECR repository (per service)  <- `docker push` / `mvn jib:build`
#   ECS cluster (Fargate)
#     task definition (per service) -> container, env, secrets, awslogs
#     service (per service)         -> keeps desired_count tasks running,
#                                      registers them in a target group
#   ALB :80
#     /api/v1/customers*, /api/v1/auth*  -> api target group (8080)
#     /api/v1/notifications*             -> notification target group (8081)
#     anything else                      -> 404
#
# Optional per service (all off by default, so the two original services plan
# exactly as before):
#   internal_ports -> extra container ports NOT routed by the ALB
#                     (e.g. gRPC 50051 of event-analytics)
#   discoverable   -> register the tasks in a Cloud Map private DNS namespace
#                     (<service>.<name>.internal) so other tasks can find them
# -----------------------------------------------------------------------------

locals {
  has_secrets = length(flatten([for s in values(var.services) : keys(s.secrets)])) > 0

  # every secret ARN referenced by any service (strip a ":key::" json suffix)
  secret_arns = distinct(flatten([
    for s in values(var.services) : [
      for arn in values(s.secrets) : regex("^(arn:[^:]+:secretsmanager:[^:]+:[^:]+:secret:[^:]+)", arn)[0]
    ]
  ]))

  # services that other tasks reach by DNS name instead of through the ALB
  discoverable = { for k, s in var.services : k => s if s.discoverable }
}

# ---- ECR --------------------------------------------------------------------
resource "aws_ecr_repository" "this" {
  for_each = var.services

  name                 = each.value.repository
  image_tag_mutability = "MUTABLE" # we push :latest; use IMMUTABLE + unique tags in prod
  force_delete         = var.force_delete_repositories

  image_scanning_configuration {
    scan_on_push = true
  }

  tags = var.tags
}

resource "aws_ecr_lifecycle_policy" "this" {
  for_each   = aws_ecr_repository.this
  repository = each.value.name

  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "keep the last 10 images"
      selection = {
        tagStatus   = "any"
        countType   = "imageCountMoreThan"
        countNumber = 10
      }
      action = { type = "expire" }
    }]
  })
}

# ---- Cluster & logs ---------------------------------------------------------
resource "aws_ecs_cluster" "this" {
  name = "${var.name}-cluster"

  setting {
    name  = "containerInsights"
    value = "enabled"
  }

  tags = var.tags
}

resource "aws_cloudwatch_log_group" "service" {
  for_each          = var.services
  name              = "/ecs/${var.name}/${each.key}"
  retention_in_days = var.log_retention_days
  tags              = var.tags
}

# ---- Execution role (what ECS needs, not what the app needs) ----------------
data "aws_iam_policy_document" "ecs_tasks_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "execution" {
  name               = "${var.name}-ecs-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

# AWS-managed policy: pull from ECR + write to CloudWatch Logs
resource "aws_iam_role_policy_attachment" "execution" {
  role       = aws_iam_role.execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

# ECS resolves `secrets` in the task definition with the EXECUTION role
data "aws_iam_policy_document" "execution_secrets" {
  statement {
    actions   = ["secretsmanager:GetSecretValue"]
    resources = local.secret_arns
  }
}

resource "aws_iam_role_policy" "execution_secrets" {
  # count must be known at PLAN time. The ARNs are unknown until the secrets
  # exist, but the env var NAMES (map keys) are known -> count on those.
  count  = local.has_secrets ? 1 : 0
  name   = "read-task-secrets"
  role   = aws_iam_role.execution.id
  policy = data.aws_iam_policy_document.execution_secrets.json
}

# ---- Task definitions & services -------------------------------------------
resource "aws_ecs_task_definition" "this" {
  for_each = var.services

  family                   = "${var.name}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = each.value.cpu
  memory                   = each.value.memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = each.value.task_role_arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64" # Jib builds arm64 images (Graviton is ~20% cheaper)
  }

  container_definitions = jsonencode([{
    name      = each.key
    image     = "${aws_ecr_repository.this[each.key].repository_url}:${each.value.image_tag}"
    essential = true

    portMappings = [for p in concat([each.value.port], each.value.internal_ports) : {
      containerPort = p
      protocol      = "tcp"
    }]

    environment = [for k, v in each.value.environment : { name = k, value = v }]
    secrets     = [for k, v in each.value.secrets : { name = k, valueFrom = v }]

    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.service[each.key].name
        awslogs-region        = var.region
        awslogs-stream-prefix = each.key
      }
    }
  }])

  tags = var.tags
}

resource "aws_ecs_service" "this" {
  for_each = var.services

  name            = each.key
  cluster         = aws_ecs_cluster.this.id
  task_definition = aws_ecs_task_definition.this[each.key].arn
  desired_count   = each.value.desired_count
  launch_type     = "FARGATE"

  network_configuration {
    subnets          = var.task_subnet_ids
    security_groups  = [var.app_security_group_id]
    assign_public_ip = var.assign_public_ip
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.this[each.key].arn
    container_name   = each.key
    container_port   = each.value.port
  }

  # Spring Boot needs a while to start: don't let ALB health checks kill it early.
  health_check_grace_period_seconds = each.value.health_check_grace_period_seconds

  # Cloud Map registration (only for discoverable services; an empty dynamic
  # block renders nothing, so the other services' plans are unchanged).
  dynamic "service_registries" {
    for_each = each.value.discoverable ? [1] : []
    content {
      registry_arn = aws_service_discovery_service.this[each.key].arn
    }
  }

  deployment_circuit_breaker {
    enable   = true
    rollback = true # a deployment whose tasks keep failing is rolled back automatically
  }

  # Don't block `terraform apply` until tasks are healthy.
  wait_for_steady_state = false

  # The listener rule must exist before ECS registers targets.
  depends_on = [aws_lb_listener_rule.this]

  tags = var.tags
}

# ---- Load balancer ----------------------------------------------------------
resource "aws_lb" "this" {
  name               = "${var.name}-alb"
  load_balancer_type = "application"
  internal           = false
  security_groups    = [var.alb_security_group_id]
  subnets            = var.public_subnet_ids

  drop_invalid_header_fields = true
  # Seconds a connection may stay silent. Long-lived streams (WebSocket, SSE)
  # must send something more often than this or the ALB closes them.
  idle_timeout = var.alb_idle_timeout
  tags         = var.tags
}

resource "aws_lb_target_group" "this" {
  for_each = var.services

  # name max 32 chars
  name        = substr("${var.name}-${each.key}", 0, 32)
  port        = each.value.port
  protocol    = "HTTP"
  target_type = "ip" # required for awsvpc / Fargate
  vpc_id      = var.vpc_id

  health_check {
    path                = each.value.health_path
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 5
  }

  deregistration_delay = 15
  tags                 = var.tags
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  # In prod: port 443 with an ACM certificate + redirect 80 -> 443.
  default_action {
    type = "fixed-response"
    fixed_response {
      content_type = "application/json"
      message_body = "{\"error\":\"no route\"}"
      status_code  = "404"
    }
  }
}

resource "aws_lb_listener_rule" "this" {
  for_each = var.services

  listener_arn = aws_lb_listener.http.arn
  priority     = each.value.priority

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.this[each.key].arn
  }

  condition {
    path_pattern {
      values = each.value.path_patterns
    }
  }
}

# ---- Service discovery (Cloud Map) -----------------------------------------
# Private DNS namespace <name>.internal inside the VPC; created only when at
# least one service is discoverable. count is based on the bool flags in
# var.services, which are known at plan time.
resource "aws_service_discovery_private_dns_namespace" "this" {
  count = length(local.discoverable) > 0 ? 1 : 0

  name        = "${var.name}.internal"
  description = "Internal service discovery for ${var.name}"
  vpc         = var.vpc_id
  tags        = var.tags
}

# One A record per running task (awsvpc tasks have their own IP).
resource "aws_service_discovery_service" "this" {
  for_each = local.discoverable

  name = each.key

  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.this[0].id
    routing_policy = "MULTIVALUE"

    dns_records {
      type = "A"
      ttl  = 10
    }
  }

  tags = var.tags
}
