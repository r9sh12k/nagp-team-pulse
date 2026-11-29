variable "name" {
  description = "Service name; also its Service Connect DNS name (e.g. habit-service)"
  type        = string
}

variable "cluster_id" {
  type = string
}

variable "cluster_name" {
  type = string
}

variable "namespace_arn" {
  type = string
}

variable "image" {
  description = "Image reference pinned by digest (one image promoted dev -> prod)"
  type        = string
}

variable "adot_image" {
  type    = string
  default = "public.ecr.aws/aws-observability/aws-otel-collector:latest"
}

variable "cpu" {
  type    = number
  default = 512
}

variable "memory" {
  type    = number
  default = 1024
}

variable "min_tasks" {
  type    = number
  default = 2
}

variable "max_tasks" {
  type    = number
  default = 10
}

variable "vpc_id" {
  type = string
}

variable "subnet_ids" {
  description = "App-tier subnets"
  type        = list(string)
}

variable "ingress_security_group_ids" {
  description = "Security groups allowed to call this service on 8080 (ALB and/or BFF)"
  type        = list(string)
  default     = []
}

variable "environment" {
  description = "Static configuration (the ECS equivalent of a ConfigMap, ADR-024)"
  type        = map(string)
  default     = {}
}

variable "secrets" {
  description = "Env var name -> Secrets Manager ARN (optionally with :json-key::)"
  type        = map(string)
  default     = {}
}

variable "migrator_secrets" {
  description = "Extra secrets of the migration task (migrator DB user); null = service has no database"
  type        = map(string)
  default     = null
}

variable "secrets_kms_key_arn" {
  type = string
}

variable "logs_kms_key_arn" {
  type    = string
  default = null
}

variable "task_policy_json" {
  description = "Least-privilege policy of the application (named resources only, no wildcards)"
  type        = string
  default     = null
}

variable "alb" {
  description = "Public route through the ALB (BFF and identity only)"
  type = object({
    listener_arn  = string
    priority      = number
    path_patterns = list(string)
  })
  default = null
}

variable "origin_secret" {
  description = "Value of the X-Origin-Verify header CloudFront adds; required when alb is set"
  type        = string
  default     = null
  sensitive   = true
}

variable "alarm_topic_arns" {
  type    = list(string)
  default = []
}

variable "log_retention_days" {
  type    = number
  default = 30
}

variable "tags" {
  type    = map(string)
  default = {}
}
