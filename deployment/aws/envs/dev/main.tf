# dev environment root (ADR-028). State lives in the S3 backend with native locking; the pipeline
# runs `terraform plan` on PRs and `apply` with approvals. Values that change per deploy (image
# digests, Lambda artifact versions) are passed by the pipeline as -var-file=release.auto.tfvars.json.

terraform {
  required_version = ">= 1.10"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    local = {
      source  = "hashicorp/local"
      version = "~> 2.5"
    }
  }

  backend "s3" {
    bucket       = "teampulse-terraform-state-dev"
    key          = "teampulse/dev.tfstate"
    region       = "ap-south-1"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "teampulse", Environment = "dev" }
  }
}

# CloudFront certificates and WAF for CloudFront live in us-east-1.
provider "aws" {
  alias  = "us_east_1"
  region = "us-east-1"
}

# Cross-region copies of RDS backups (assumption A2: ap-south-2).
provider "aws" {
  alias  = "backup"
  region = var.backup_region
}

module "teampulse" {
  source = "../../stacks/teampulse"
  providers = {
    aws           = aws
    aws.us_east_1 = aws.us_east_1
    aws.backup    = aws.backup
  }

  environment                = "dev"
  routing_file               = "${path.root}/../../events/routing.yaml"
  domain_name                = var.domain_name
  hosted_zone_id             = var.hosted_zone_id
  alb_certificate_arn        = var.alb_certificate_arn
  alb_origin_domain          = var.alb_origin_domain
  cloudfront_certificate_arn = var.cloudfront_certificate_arn
  vpc_cidr                   = "10.40.0.0/16"
  az_count                   = 2
  single_nat_gateway         = true
  enable_interface_endpoints = false
  db_instance_class          = "db.t4g.medium"
  db_multi_az                = false
  db_allocated_storage_gb    = 20
  backup_replica_kms_key_arn = var.backup_replica_kms_key_arn
  deletion_protection        = false
  min_tasks_floor            = 1
  min_tasks_cap              = 1     # one task per service: ~$290/month instead of ~$460 (docs/aws-deployment.md)
  max_tasks                  = 4
  ecr_registry               = var.ecr_registry
  image_digests              = var.image_digests
  artifact_bucket            = var.artifact_bucket
  lambda_artifact_versions   = var.lambda_artifact_versions
  page_emails                = var.page_emails
  budget_emails              = var.budget_emails
  monthly_budget_usd         = 400
  dmarc_report_address       = var.dmarc_report_address
  bootstrap_admin_email      = var.bootstrap_admin_email
}
