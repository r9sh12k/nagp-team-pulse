variable "name" {
  type = string
}

variable "region" {
  type = string
}

variable "alb_arn_suffix" {
  type = string
}

variable "queue_names" {
  type    = list(string)
  default = []
}

variable "kms_key_arn" {
  type = string
}

variable "page_emails" {
  description = "On-call addresses (replace with the paging integration in production)"
  type        = list(string)
  default     = []
}

variable "budget_emails" {
  type    = list(string)
  default = []
}

variable "monthly_budget_usd" {
  type    = number
  default = 3000
}

variable "tags" {
  type    = map(string)
  default = {}
}
