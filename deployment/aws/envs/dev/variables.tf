variable "region" {
  type    = string
  default = "ap-south-1"
}

variable "backup_region" {
  type    = string
  default = "ap-south-2"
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

variable "backup_replica_kms_key_arn" {
  type    = string
  default = null
}

variable "ecr_registry" {
  type = string
}

variable "image_digests" {
  description = "Set by the pipeline (release.auto.tfvars.json)"
  type        = map(string)
}

variable "artifact_bucket" {
  type = string
}

variable "lambda_artifact_versions" {
  description = "Set by the pipeline (release.auto.tfvars.json)"
  type        = map(string)
}

variable "page_emails" {
  type    = list(string)
  default = []
}

variable "budget_emails" {
  type    = list(string)
  default = []
}

variable "dmarc_report_address" {
  type = string
}

variable "bootstrap_admin_email" {
  description = "First org admin (created once, password from the bootstrap-admin-password secret)"
  type        = string
  default     = ""
}
