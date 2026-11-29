variable "name" {
  type = string
}

variable "namespace" {
  description = "Service Connect namespace, e.g. teampulse.local"
  type        = string
}

variable "tags" {
  type    = map(string)
  default = {}
}
