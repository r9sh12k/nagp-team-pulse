variable "name_prefix" {
  description = "Prefix for queues, rules and schedules, e.g. tp-dev"
  type        = string
}

variable "routing_file" {
  description = "Path to events/routing.yaml"
  type        = string
}

variable "kms_key_arn" {
  type = string
}

variable "lambda_timeout_seconds" {
  description = "Visibility timeout of Lambda queues is 6 x the function timeout (Backend.md §9.2)"
  type        = number
  default     = 30
}

variable "page_topic_arns" {
  type    = list(string)
  default = []
}

variable "tags" {
  type    = map(string)
  default = {}
}
