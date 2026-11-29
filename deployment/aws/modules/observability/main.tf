# CloudWatch as the single pane (ADR-023): alarm topics and the platform-level alarms of the catalog in
# Backend.md §9.3 — latency, API failures, authentication issues, outbox lag, circuit breakers,
# reconciliation drift, erasure overdue — plus the "Event pipeline" dashboard and the budget.
# Per-resource alarms (queues, tasks, Lambdas, tables) live in their own modules.

resource "aws_sns_topic" "page" {
  name              = "${var.name}-page"
  kms_master_key_id = var.kms_key_arn
  tags              = var.tags
}

resource "aws_sns_topic" "ticket" {
  name              = "${var.name}-ticket"
  kms_master_key_id = var.kms_key_arn
  tags              = var.tags
}

resource "aws_sns_topic_subscription" "page_email" {
  for_each  = toset(var.page_emails)
  topic_arn = aws_sns_topic.page.arn
  protocol  = "email"
  endpoint  = each.value
}

locals {
  # Custom metrics published through ADOT (Micrometer names, OTLP -> CloudWatch namespace "TeamPulse").
  custom_alarms = {
    outbox-lag = {
      metric = "outbox_oldest_age_seconds", stat = "Maximum", threshold = 60, periods = 3,
      topic  = aws_sns_topic.page.arn, runbook = "outbox-lag"
    }
    circuit-open = {
      metric = "resilience4j_circuitbreaker_state_open", stat = "Maximum", threshold = 0, periods = 2,
      topic  = aws_sns_topic.ticket.arn, runbook = "circuit-open"
    }
    reconciliation-drift = {
      metric = "insight_reconciliation_drift_pct", stat = "Maximum", threshold = 0.5, periods = 1,
      topic  = aws_sns_topic.ticket.arn, runbook = "insight-rebuild"
    }
    erasure-overdue = {
      metric = "erasure_overdue_requests", stat = "Maximum", threshold = 0, periods = 1,
      topic  = aws_sns_topic.page.arn, runbook = "erasure-overdue"
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "latency_p95" {
  alarm_name          = "${var.name}-api-latency-p95"
  alarm_description   = "ALB p95 latency > 500 ms. Runbook: docs/runbooks/latency.md"
  namespace           = "AWS/ApplicationELB"
  metric_name         = "TargetResponseTime"
  dimensions          = { LoadBalancer = var.alb_arn_suffix }
  extended_statistic  = "p95"
  period              = 60
  evaluation_periods  = 10
  datapoints_to_alarm = 5
  threshold           = 0.5
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.page.arn]
  tags                = var.tags
}

resource "aws_cloudwatch_metric_alarm" "api_5xx_rate" {
  alarm_name          = "${var.name}-api-5xx-rate"
  alarm_description   = "5xx > 1 % of requests. Runbook: docs/runbooks/api-failures.md"
  evaluation_periods  = 5
  threshold           = 1
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.page.arn]

  metric_query {
    id          = "rate"
    expression  = "100 * (errors / MAX([requests, 1]))"
    label       = "5xx %"
    return_data = true
  }
  metric_query {
    id = "errors"
    metric {
      namespace   = "AWS/ApplicationELB"
      metric_name = "HTTPCode_Target_5XX_Count"
      dimensions  = { LoadBalancer = var.alb_arn_suffix }
      stat        = "Sum"
      period      = 60
    }
  }
  metric_query {
    id = "requests"
    metric {
      namespace   = "AWS/ApplicationELB"
      metric_name = "RequestCount"
      dimensions  = { LoadBalancer = var.alb_arn_suffix }
      stat        = "Sum"
      period      = 60
    }
  }
  tags = var.tags
}

# "Authentication issues": BFF/identity 4xx surge (401/403 tracked in detail by service metrics).
resource "aws_cloudwatch_metric_alarm" "auth_failures" {
  alarm_name          = "${var.name}-auth-failures"
  alarm_description   = "Authentication failures above baseline. Runbook: docs/runbooks/authentication.md"
  namespace           = "TeamPulse"
  metric_name         = "http_server_requests_unauthorized"
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  threshold           = 20
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.page.arn]
  tags                = var.tags
}

resource "aws_cloudwatch_metric_alarm" "custom" {
  for_each            = local.custom_alarms
  alarm_name          = "${var.name}-${each.key}"
  alarm_description   = "Runbook: docs/runbooks/${each.value.runbook}.md"
  namespace           = "TeamPulse"
  metric_name         = each.value.metric
  statistic           = each.value.stat
  period              = 60
  evaluation_periods  = each.value.periods
  threshold           = each.value.threshold
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [each.value.topic]
  tags                = var.tags
}

resource "aws_cloudwatch_dashboard" "pipeline" {
  dashboard_name = "${var.name}-event-pipeline"
  dashboard_body = jsonencode({
    widgets = [
      {
        type = "metric", x = 0, y = 0, width = 12, height = 6
        properties = {
          title   = "Outbox lag (s)"
          region  = var.region
          metrics = [["TeamPulse", "outbox_oldest_age_seconds"]]
          stat    = "Maximum"
          period  = 60
        }
      },
      {
        type = "metric", x = 12, y = 0, width = 12, height = 6
        properties = {
          title   = "Queue age (s)"
          region  = var.region
          metrics = [for q in var.queue_names : ["AWS/SQS", "ApproximateAgeOfOldestMessage", "QueueName", q]]
          stat    = "Maximum"
          period  = 60
        }
      },
    ]
  })
}

resource "aws_budgets_budget" "monthly" {
  name         = "${var.name}-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.monthly_budget_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  dynamic "notification" {
    for_each = [80, 100]
    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value
      threshold_type             = "PERCENTAGE"
      notification_type          = "ACTUAL"
      subscriber_email_addresses = var.budget_emails
    }
  }
}
