terraform {
  required_providers {
    aws = {
      source                = "hashicorp/aws"
      configuration_aliases = [aws.backup]
    }
    local = {
      source = "hashicorp/local"
    }
  }
}

variable "name" {
  type = string
}

variable "vpc_id" {
  type = string
}

variable "data_subnet_ids" {
  type = list(string)
}

variable "databases" {
  description = "Logical databases, one per service (identity, habit, tracking, challenge, notification, bff)"
  type        = list(string)
}

variable "engine_version" {
  type    = string
  default = "18"
}

variable "instance_class" {
  description = "Memory-optimised Graviton class (Backend.md §9.5)"
  type        = string
  default     = "db.r8g.large"
}

variable "allocated_storage_gb" {
  type    = number
  default = 100
}

variable "max_allocated_storage_gb" {
  type    = number
  default = 1000
}

variable "multi_az" {
  type    = bool
  default = true
}

variable "kms_key_arn" {
  type = string
}

variable "backup_replica_kms_key_arn" {
  description = "KMS key in the backup region; null disables cross-region backup replication"
  type        = string
  default     = null
}

variable "deletion_protection" {
  type    = bool
  default = true
}

variable "tags" {
  type    = map(string)
  default = {}
}
