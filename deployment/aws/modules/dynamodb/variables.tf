variable "name" {
  description = "Table name, e.g. tp-challenge"
  type        = string
}

variable "global_secondary_indexes" {
  type = list(object({
    name               = string
    hash_key           = string
    hash_key_type      = string
    range_key          = string
    range_key_type     = string
    non_key_attributes = list(string)
  }))
  default = []
}

variable "kms_key_arn" {
  type = string
}

variable "deletion_protection" {
  type    = bool
  default = true
}

variable "alarm_topic_arns" {
  type    = list(string)
  default = []
}

variable "tags" {
  type    = map(string)
  default = {}
}
