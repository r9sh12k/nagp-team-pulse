variable "environment" {
  description = "dev | staging | prod"
  type        = string

  validation {
    condition     = contains(["dev", "staging", "prod"], var.environment)
    error_message = "environment must be dev, staging or prod."
  }
}

variable "routing_file" {
  type = string
}

variable "domain_name" {
  type = string
}

variable "hosted_zone_id" {
  type = string
}

variable "alb_certificate_arn" {
  type = string
}

variable "alb_origin_domain" {
  type = string
}

variable "cloudfront_certificate_arn" {
  type = string
}

variable "vpc_cidr" {
  type    = string
  default = "10.40.0.0/16"
}

variable "az_count" {
  type    = number
  default = 3
}

variable "single_nat_gateway" {
  type    = bool
  default = false
}

variable "enable_interface_endpoints" {
  type    = bool
  default = true
}

variable "db_instance_class" {
  type    = string
  default = "db.r8g.large"
}

variable "db_multi_az" {
  type    = bool
  default = true
}

variable "backup_replica_kms_key_arn" {
  type    = string
  default = null
}

variable "deletion_protection" {
  type    = bool
  default = true
}

variable "ecr_registry" {
  description = "Registry of the shared account, e.g. 123456789012.dkr.ecr.ap-south-1.amazonaws.com"
  type        = string
}

variable "image_digests" {
  description = "Service name -> image digest (sha256:...) promoted by the pipeline"
  type        = map(string)
}

variable "artifact_bucket" {
  type = string
}

variable "lambda_artifact_versions" {
  description = "Function name -> artifact version (git SHA)"
  type        = map(string)
}

variable "min_tasks_cap" {
  description = "Upper bound on min tasks for every service (dev: 1, so each service runs a single task)"
  type        = number
  default     = 100
}

variable "db_allocated_storage_gb" {
  description = "Initial RDS storage; storage autoscaling grows it as needed"
  type        = number
  default     = 100
}

variable "min_tasks_floor" {
  description = "Lower bound on min tasks for every service (1 in dev)"
  type        = number
  default     = 2
}

variable "max_tasks" {
  type    = number
  default = 10
}

variable "page_emails" {
  type    = list(string)
  default = []
}

variable "budget_emails" {
  type    = list(string)
  default = []
}

variable "monthly_budget_usd" {
  type    = number
  default = 3000
}

variable "dmarc_report_address" {
  type = string
}

variable "tags" {
  type    = map(string)
  default = {}
}

variable "bootstrap_admin_email" {
  description = "First org admin, created on the first start with the password in the bootstrap-admin-password secret"
  type        = string
  default     = ""
}
