# One TeamPulse microservice on ECS Fargate (ADR-008, ADR-026, ADR-028). Packages everything a service
# needs in one place so "private networking and role separation" stays manageable (DECISIONS.md,
# case-study trade-offs): security group, task role (least privilege, passed in), execution role
# (secrets only), log group, ADOT sidecar, Service Connect, optional ALB route, autoscaling, the
# pre-deploy migration task definition and the standard alarms.

data "aws_region" "current" {}

locals {
  container_name = var.name
  environment = concat(
    [for k, v in var.environment : { name = k, value = v }],
    [{ name = "SPRING_PROFILES_ACTIVE", value = "aws" }, { name = "OTEL_EXPORTER_OTLP_ENDPOINT", value = "http://localhost:4318" }],
  )
  secrets = [for k, arn in var.secrets : { name = k, valueFrom = arn }]

  app_container = {
    name                   = local.container_name
    image                  = var.image
    essential              = true
    readonlyRootFilesystem = true # writable /tmp volume below (Backend.md §10.4)
    user                   = "10001"
    portMappings = [
      { name = "http", containerPort = 8080, protocol = "tcp", appProtocol = "http" },
      { name = "management", containerPort = 8081, protocol = "tcp" },
    ]
    environment = local.environment
    secrets     = local.secrets
    mountPoints = [{ sourceVolume = "tmp", containerPath = "/tmp", readOnly = false }]
    healthCheck = {
      command     = ["CMD-SHELL", "curl -fsS http://localhost:8081/actuator/health/liveness || exit 1"]
      interval    = 15
      timeout     = 5
      retries     = 3
      startPeriod = 60
    }
    stopTimeout = 30 # > spring.lifecycle.timeout-per-shutdown-phase (25 s)
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this.name
        awslogs-region        = data.aws_region.current.region
        awslogs-stream-prefix = "app"
      }
    }
  }

  adot_container = {
    name      = "adot-collector"
    image     = var.adot_image
    essential = false
    command   = ["--config=/etc/ecs/ecs-cloudwatch-xray.yaml"]
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this.name
        awslogs-region        = data.aws_region.current.region
        awslogs-stream-prefix = "adot"
      }
    }
  }
}

resource "aws_cloudwatch_log_group" "this" {
  name              = "/ecs/${var.cluster_name}/${var.name}"
  retention_in_days = var.log_retention_days
  kms_key_id        = var.logs_kms_key_arn
  tags              = var.tags
}

# --- IAM -----------------------------------------------------------------------------------------

data "aws_iam_policy_document" "ecs_tasks_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

# Execution role: pull the image, write logs, read exactly this service's secrets.
resource "aws_iam_role" "execution" {
  name               = "${var.cluster_name}-${var.name}-exec"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

resource "aws_iam_role_policy_attachment" "execution_managed" {
  role       = aws_iam_role.execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

data "aws_iam_policy_document" "execution_secrets" {
  count = length(var.secrets) > 0 ? 1 : 0
  statement {
    actions = ["secretsmanager:GetSecretValue"]
    # Strip an optional ":json-key:stage:version" suffix: IAM needs the plain secret ARN.
    resources = distinct([for arn in values(var.secrets) : join(":", slice(split(":", arn), 0, 7))])
  }
  statement {
    actions   = ["kms:Decrypt"]
    resources = [var.secrets_kms_key_arn]
  }
}

resource "aws_iam_role_policy" "execution_secrets" {
  count  = length(var.secrets) > 0 ? 1 : 0
  name   = "secrets"
  role   = aws_iam_role.execution.id
  policy = data.aws_iam_policy_document.execution_secrets[0].json
}

# Task role: the application's own AWS permissions, scoped to named resources by the caller.
resource "aws_iam_role" "task" {
  name               = "${var.cluster_name}-${var.name}-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

resource "aws_iam_role_policy" "task" {
  count  = var.task_policy_json == null ? 0 : 1
  name   = "app"
  role   = aws_iam_role.task.id
  policy = var.task_policy_json
}

resource "aws_iam_role_policy_attachment" "task_xray" {
  role       = aws_iam_role.task.name
  policy_arn = "arn:aws:iam::aws:policy/AWSXRayDaemonWriteAccess"
}

resource "aws_iam_role_policy_attachment" "task_cloudwatch" {
  role       = aws_iam_role.task.name
  policy_arn = "arn:aws:iam::aws:policy/CloudWatchAgentServerPolicy"
}

# --- Network -------------------------------------------------------------------------------------

resource "aws_security_group" "this" {
  name_prefix = "${var.cluster_name}-${var.name}-"
  description = "${var.name} tasks"
  vpc_id      = var.vpc_id

  dynamic "ingress" {
    for_each = var.ingress_security_group_ids
    content {
      description     = "HTTP from allowed callers"
      from_port       = 8080
      to_port         = 8080
      protocol        = "tcp"
      security_groups = [ingress.value]
    }
  }
  egress {
    description = "HTTPS to AWS endpoints and other services; PostgreSQL"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
  tags = var.tags

  lifecycle {
    create_before_destroy = true
  }
}

# --- Task definitions ----------------------------------------------------------------------------

resource "aws_ecs_task_definition" "app" {
  family                   = "${var.cluster_name}-${var.name}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = var.cpu
  memory                   = var.memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task.arn
  container_definitions    = jsonencode([local.app_container, local.adot_container])

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }

  volume {
    name = "tmp"
  }
  tags = var.tags
}

# Same image, profile "migrate", migrator credentials; run by the pipeline before each deployment (ADR-013).
resource "aws_ecs_task_definition" "migrate" {
  count                    = var.migrator_secrets == null ? 0 : 1
  family                   = "${var.cluster_name}-${var.name}-migrate"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 512
  memory                   = 1024
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task.arn
  # A one-off task: no ports, no health check, profile "migrate" and the migrator credentials.
  container_definitions = jsonencode([merge(
    { for k, v in local.app_container : k => v if !contains(["healthCheck", "portMappings"], k) },
    {
      environment = [for e in local.environment : e.name == "SPRING_PROFILES_ACTIVE" ? { name = e.name, value = "aws,migrate" } : e]
      secrets     = concat(local.secrets, [for k, arn in var.migrator_secrets : { name = k, valueFrom = arn }])
    },
  )])

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }

  volume {
    name = "tmp"
  }
  tags = var.tags
}

# --- Load balancer (only BFF and identity are public, ADR-009) -----------------------------------

resource "aws_lb_target_group" "this" {
  count                = var.alb == null ? 0 : 1
  name                 = substr("${var.cluster_name}-${var.name}", 0, 32)
  port                 = 8080
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = var.vpc_id
  deregistration_delay = 30

  health_check {
    path                = "/actuator/health/readiness"
    port                = "8081"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
  tags = var.tags
}

resource "aws_lb_listener_rule" "this" {
  count        = var.alb == null ? 0 : 1
  listener_arn = var.alb.listener_arn
  priority     = var.alb.priority

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.this[0].arn
  }
  condition {
    path_pattern {
      values = var.alb.path_patterns
    }
  }
  condition { # only requests that came through CloudFront
    http_header {
      http_header_name = "X-Origin-Verify"
      values           = [var.origin_secret]
    }
  }
}

# --- Service -------------------------------------------------------------------------------------

resource "aws_ecs_service" "this" {
  name                               = var.name
  cluster                            = var.cluster_id
  task_definition                    = aws_ecs_task_definition.app.arn
  desired_count                      = var.min_tasks
  launch_type                        = "FARGATE"
  enable_execute_command             = false
  propagate_tags                     = "SERVICE"
  health_check_grace_period_seconds  = var.alb == null ? null : 60
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200

  network_configuration {
    subnets          = var.subnet_ids
    security_groups  = [aws_security_group.this.id]
    assign_public_ip = false
  }

  service_connect_configuration {
    enabled   = true
    namespace = var.namespace_arn
    service {
      port_name      = "http"
      discovery_name = var.name
      client_alias {
        port     = 8080
        dns_name = var.name
      }
    }
  }

  dynamic "load_balancer" {
    for_each = var.alb == null ? [] : [1]
    content {
      target_group_arn = aws_lb_target_group.this[0].arn
      container_name   = local.container_name
      container_port   = 8080
    }
  }

  # Failed deployments roll back automatically; the pipeline performs the canary shift (ADR-028).
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  alarms {
    enable      = true
    rollback    = true
    alarm_names = [aws_cloudwatch_metric_alarm.running_tasks.alarm_name]
  }

  # The pipeline owns task-definition revisions; Terraform must not fight it (Backend.md §11).
  lifecycle {
    ignore_changes = [task_definition, desired_count]
  }
  tags = var.tags
}

# --- Autoscaling (target tracking on CPU, Backend.md §9.5) ----------------------------------------

resource "aws_appautoscaling_target" "this" {
  service_namespace  = "ecs"
  resource_id        = "service/${var.cluster_name}/${aws_ecs_service.this.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  min_capacity       = var.min_tasks
  max_capacity       = var.max_tasks
}

resource "aws_appautoscaling_policy" "cpu" {
  name               = "${var.name}-cpu"
  policy_type        = "TargetTrackingScaling"
  service_namespace  = aws_appautoscaling_target.this.service_namespace
  resource_id        = aws_appautoscaling_target.this.resource_id
  scalable_dimension = aws_appautoscaling_target.this.scalable_dimension

  target_tracking_scaling_policy_configuration {
    target_value       = 60
    scale_in_cooldown  = 300
    scale_out_cooldown = 60
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
  }
}

# --- Standard alarms ("service restarts", Backend.md §9.3) ---------------------------------------

resource "aws_cloudwatch_metric_alarm" "running_tasks" {
  alarm_name          = "${var.cluster_name}-${var.name}-running-below-desired"
  alarm_description   = "Running tasks below the minimum. Runbook: docs/runbooks/service-restarts.md"
  namespace           = "ECS/ContainerInsights"
  metric_name         = "RunningTaskCount"
  dimensions          = { ClusterName = var.cluster_name, ServiceName = var.name }
  statistic           = "Minimum"
  period              = 60
  evaluation_periods  = 5
  threshold           = var.min_tasks
  comparison_operator = "LessThanThreshold"
  treat_missing_data  = "breaching"
  alarm_actions       = var.alarm_topic_arns
  ok_actions          = var.alarm_topic_arns
  tags                = var.tags
}
