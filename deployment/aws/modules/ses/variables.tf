variable "name" {
  type = string
}

variable "region" {
  type = string
}

variable "sending_domain" {
  description = "Dedicated sending subdomain, e.g. mail.teampulse.example.com"
  type        = string
}

variable "hosted_zone_id" {
  type = string
}

variable "configuration_set_name" {
  type    = string
  default = "teampulse"
}

variable "dmarc_report_address" {
  type = string
}

variable "kms_key_arn" {
  type = string
}

variable "tags" {
  type    = map(string)
  default = {}
}
