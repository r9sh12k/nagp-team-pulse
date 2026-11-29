variable "name" {
  description = "Name prefix, e.g. teampulse-dev"
  type        = string
}

variable "cidr_block" {
  description = "VPC CIDR; split into 3 tiers x up to 4 AZs of /20 (for a /16)"
  type        = string
  default     = "10.40.0.0/16"
}

variable "az_count" {
  description = "Number of availability zones (3 in staging/prod)"
  type        = number
  default     = 3

  validation {
    condition     = var.az_count >= 2 && var.az_count <= 4
    error_message = "az_count must be between 2 and 4."
  }
}

variable "single_nat_gateway" {
  description = "One shared NAT gateway (dev) instead of one per AZ"
  type        = bool
  default     = false
}

variable "enable_interface_endpoints" {
  description = "Interface endpoints for AWS APIs; dev may disable some to save cost"
  type        = bool
  default     = true
}

variable "tags" {
  description = "Tags applied to every resource"
  type        = map(string)
  default     = {}
}
