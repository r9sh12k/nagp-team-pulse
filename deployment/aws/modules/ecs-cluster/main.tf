# ECS on Fargate (ADR-008) with Container Insights and a Service Connect namespace for service
# discovery and client-side load balancing between BFF and services (ADR-010).

resource "aws_service_discovery_http_namespace" "this" {
  name        = var.namespace
  description = "Service Connect namespace of ${var.name}"
  tags        = var.tags
}

resource "aws_ecs_cluster" "this" {
  name = var.name

  setting {
    name  = "containerInsights"
    value = "enhanced"
  }

  service_connect_defaults {
    namespace = aws_service_discovery_http_namespace.this.arn
  }
  tags = var.tags
}

resource "aws_ecs_cluster_capacity_providers" "this" {
  cluster_name       = aws_ecs_cluster.this.name
  capacity_providers = ["FARGATE", "FARGATE_SPOT"]

  default_capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
    base              = 1
  }
}

# Task-stopped events feed the "service restarts" alarm (Backend.md §9.3).
resource "aws_cloudwatch_event_rule" "task_stopped" {
  name        = "${var.name}-task-stopped"
  description = "ECS tasks of ${var.name} that stopped"
  event_pattern = jsonencode({
    source        = ["aws.ecs"]
    "detail-type" = ["ECS Task State Change"]
    detail = {
      clusterArn = [aws_ecs_cluster.this.arn]
      lastStatus = ["STOPPED"]
    }
  })
  tags = var.tags
}

resource "aws_cloudwatch_log_group" "task_events" {
  name              = "/aws/events/${var.name}/task-stopped"
  retention_in_days = 30
  tags              = var.tags
}

resource "aws_cloudwatch_event_target" "task_stopped_logs" {
  rule = aws_cloudwatch_event_rule.task_stopped.name
  arn  = aws_cloudwatch_log_group.task_events.arn
}

# EventBridge needs permission to write into the log group.
data "aws_iam_policy_document" "events_to_logs" {
  statement {
    actions   = ["logs:CreateLogStream", "logs:PutLogEvents"]
    resources = ["${aws_cloudwatch_log_group.task_events.arn}:*"]
    principals {
      type        = "Service"
      identifiers = ["events.amazonaws.com", "delivery.logs.amazonaws.com"]
    }
  }
}

resource "aws_cloudwatch_log_resource_policy" "events_to_logs" {
  policy_name     = "${var.name}-task-events"
  policy_document = data.aws_iam_policy_document.events_to_logs.json
}
