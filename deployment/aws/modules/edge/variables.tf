variable "name" {
  type = string
}

variable "domain_name" {
  description = "Public hostname, e.g. teampulse.example.com"
  type        = string
}

variable "hosted_zone_id" {
  type = string
}

variable "vpc_id" {
  type = string
}

variable "vpc_cidr" {
  type = string
}

variable "public_subnet_ids" {
  type = list(string)
}

variable "alb_certificate_arn" {
  description = "ACM certificate in the stack region for the ALB origin hostname"
  type        = string
}

variable "alb_origin_domain" {
  description = "DNS name CloudFront uses to reach the ALB (covered by alb_certificate_arn)"
  type        = string
}

variable "cloudfront_certificate_arn" {
  description = "ACM certificate in us-east-1 for domain_name"
  type        = string
}

variable "origin_secret" {
  description = "Secret header value proving a request came through CloudFront (from Secrets Manager)"
  type        = string
  sensitive   = true
}

variable "waf_rate_limit_per_5min" {
  description = "Requests per IP per 5 minutes before WAF blocks"
  type        = number
  default     = 20000
}

variable "deletion_protection" {
  type    = bool
  default = true
}

variable "tags" {
  type    = map(string)
  default = {}
}
