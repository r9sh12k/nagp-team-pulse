variable "name" {
  type = string
}

variable "handler" {
  description = "Handler from routing.yaml, e.g. com.teampulse.tracking.streak.StreakCalculatorHandler::handleRequest"
  type        = string
}

variable "artifact_bucket" {
  type = string
}

variable "artifact_key" {
  description = "Shaded *-lambda.jar uploaded by the pipeline (one artifact per commit)"
  type        = string
}

variable "queue_arn" {
  type = string
}

variable "table_arn" {
  type = string
}

variable "event_bus_arn" {
  type = string
}

variable "kms_key_arn" {
  type = string
}

variable "secret_arns" {
  type    = list(string)
  default = []
}

variable "environment" {
  type    = map(string)
  default = {}
}

variable "memory_mb" {
  type    = number
  default = 1024
}

variable "timeout_seconds" {
  type    = number
  default = 30
}

variable "max_concurrency" {
  description = "Maximum concurrent batches from the queue (protects DynamoDB hot keys)"
  type        = number
  default     = 20
}

variable "log_retention_days" {
  type    = number
  default = 30
}

variable "alarm_topic_arns" {
  type    = list(string)
  default = []
}

variable "tags" {
  type    = map(string)
  default = {}
}
