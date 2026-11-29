# Messaging topology (ADR-015, ADR-021), generated from events/routing.yaml:
#   teampulse-bus (+ 35-day archive) -> one EventBridge rule per consumer -> its SQS queue (+ DLQ)
#   EventBridge Scheduler ticks -> the consumer's queue directly
# Every queue has a DLQ (maxReceiveCount from routing.yaml) and the "queue depth" alarms of §9.3.

locals {
  routing   = yamldecode(file(var.routing_file))
  consumers = local.routing.consumers
  schedules = try(local.routing.schedules, {})
}

data "aws_caller_identity" "current" {}

resource "aws_cloudwatch_event_bus" "this" {
  name               = local.routing.bus
  kms_key_identifier = var.kms_key_arn
  tags               = var.tags
}

resource "aws_cloudwatch_event_archive" "this" {
  name             = "${local.routing.bus}-archive"
  event_source_arn = aws_cloudwatch_event_bus.this.arn
  retention_days   = local.routing.archiveRetentionDays # operational replay only (ADR-030)
}

# --- Queues --------------------------------------------------------------------------------------

resource "aws_sqs_queue" "dlq" {
  for_each                          = local.consumers
  name                              = "${var.name_prefix}-${each.key}-dlq"
  message_retention_seconds         = 1209600 # 14 days for investigation and redrive
  kms_master_key_id                 = var.kms_key_arn
  kms_data_key_reuse_period_seconds = 300
  tags                              = var.tags
}

resource "aws_sqs_queue" "this" {
  for_each                          = local.consumers
  name                              = "${var.name_prefix}-${each.key}"
  visibility_timeout_seconds        = each.value.kind == "lambda" ? 6 * var.lambda_timeout_seconds : 180
  message_retention_seconds         = 345600
  receive_wait_time_seconds         = 20
  kms_master_key_id                 = var.kms_key_arn
  kms_data_key_reuse_period_seconds = 300
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.dlq[each.key].arn
    maxReceiveCount     = each.value.maxReceiveCount
  })
  tags = var.tags
}

resource "aws_sqs_queue_redrive_allow_policy" "dlq" {
  for_each  = local.consumers
  queue_url = aws_sqs_queue.dlq[each.key].id
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = [aws_sqs_queue.this[each.key].arn]
  })
}

data "aws_iam_policy_document" "queue" {
  for_each = local.consumers

  statement {
    sid       = "EventBridgeRule"
    actions   = ["sqs:SendMessage"]
    resources = [aws_sqs_queue.this[each.key].arn]
    principals {
      type        = "Service"
      identifiers = ["events.amazonaws.com"]
    }
    condition {
      test     = "ArnEquals"
      variable = "aws:SourceArn"
      values   = [aws_cloudwatch_event_rule.consumer[each.key].arn]
    }
  }

  dynamic "statement" {
    for_each = [for s in values(local.schedules) : s if s.target == each.key]
    content {
      sid       = "Scheduler${replace(statement.value.detailType, ".", "")}"
      actions   = ["sqs:SendMessage"]
      resources = [aws_sqs_queue.this[each.key].arn]
      principals {
        type        = "AWS"
        identifiers = [aws_iam_role.scheduler.arn]
      }
    }
  }
}

resource "aws_sqs_queue_policy" "this" {
  for_each  = local.consumers
  queue_url = aws_sqs_queue.this[each.key].id
  policy    = data.aws_iam_policy_document.queue[each.key].json
}

# --- Rules ---------------------------------------------------------------------------------------

resource "aws_cloudwatch_event_rule" "consumer" {
  for_each       = local.consumers
  name           = "${var.name_prefix}-to-${each.key}"
  event_bus_name = aws_cloudwatch_event_bus.this.name
  event_pattern  = jsonencode({ "detail-type" = each.value.events })
  tags           = var.tags
}

resource "aws_cloudwatch_event_target" "consumer" {
  for_each       = local.consumers
  rule           = aws_cloudwatch_event_rule.consumer[each.key].name
  event_bus_name = aws_cloudwatch_event_bus.this.name
  arn            = aws_sqs_queue.this[each.key].arn
}

# --- Scheduler ticks (ADR-021) -------------------------------------------------------------------

data "aws_iam_policy_document" "scheduler_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["scheduler.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [data.aws_caller_identity.current.account_id]
    }
  }
}

resource "aws_iam_role" "scheduler" {
  name               = "${var.name_prefix}-scheduler"
  assume_role_policy = data.aws_iam_policy_document.scheduler_assume.json
  tags               = var.tags
}

data "aws_iam_policy_document" "scheduler" {
  statement {
    actions   = ["sqs:SendMessage"]
    resources = [for s in values(local.schedules) : aws_sqs_queue.this[s.target].arn]
  }
  statement {
    actions   = ["kms:GenerateDataKey", "kms:Decrypt"]
    resources = [var.kms_key_arn]
  }
}

resource "aws_iam_role_policy" "scheduler" {
  name   = "send-ticks"
  role   = aws_iam_role.scheduler.id
  policy = data.aws_iam_policy_document.scheduler.json
}

resource "aws_scheduler_schedule" "tick" {
  for_each                     = local.schedules
  name                         = "${var.name_prefix}-${each.key}"
  schedule_expression          = each.value.expression
  schedule_expression_timezone = "UTC"

  flexible_time_window {
    mode = "OFF"
  }

  target {
    arn      = aws_sqs_queue.this[each.value.target].arn
    role_arn = aws_iam_role.scheduler.arn
    # Same shape as an EventBridge delivery so the consumer's dispatcher handles it uniformly; the
    # execution id becomes a deterministic event id, so a redelivered tick de-duplicates.
    input = jsonencode({
      "detail-type" = each.value.detailType
      source        = "teampulse.scheduler"
      detail = {
        eventId    = "<aws.scheduler.execution-id>"
        type       = split(".v", each.value.detailType)[0]
        version    = 1
        occurredAt = "<aws.scheduler.scheduled-time>"
        data       = { scheduledTime = "<aws.scheduler.scheduled-time>" }
      }
    })
    retry_policy {
      maximum_retry_attempts       = 3
      maximum_event_age_in_seconds = 900
    }
  }
}

# --- Queue-depth alarms (Backend.md §9.3) --------------------------------------------------------

resource "aws_cloudwatch_metric_alarm" "dlq_visible" {
  for_each            = local.consumers
  alarm_name          = "${var.name_prefix}-${each.key}-dlq-not-empty"
  alarm_description   = "Messages in the ${each.key} DLQ. Runbook: docs/runbooks/dlq-redrive.md"
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  dimensions          = { QueueName = aws_sqs_queue.dlq[each.key].name }
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = var.page_topic_arns
  tags                = var.tags
}

resource "aws_cloudwatch_metric_alarm" "oldest_message" {
  for_each            = local.consumers
  alarm_name          = "${var.name_prefix}-${each.key}-queue-age"
  alarm_description   = "Oldest message in ${each.key} older than 5 min. Runbook: docs/runbooks/queue-backlog.md"
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateAgeOfOldestMessage"
  dimensions          = { QueueName = aws_sqs_queue.this[each.key].name }
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  threshold           = 300
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = var.page_topic_arns
  tags                = var.tags
}
