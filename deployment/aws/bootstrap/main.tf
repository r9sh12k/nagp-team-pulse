# One-time account bootstrap (docs/aws-deployment.md, step 1). Run once per AWS account with an admin profile:
#
#   cd deployment/aws/bootstrap
#   terraform init && terraform apply -var github_repository=<owner>/<repo>
#
# Creates what every environment root and the pipelines need before anything else can run: the Terraform state
# buckets, the ECR repositories, the Lambda artifact bucket and the GitHub Actions roles (OIDC, no stored keys).
# Its own state is local on purpose (it creates the state buckets); keep terraform.tfstate safe or re-import.

terraform {
  required_version = ">= 1.10"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { project = "teampulse", managed-by = "terraform", stack = "bootstrap" }
  }
}

variable "region" {
  type    = string
  default = "ap-south-1"
}

variable "github_repository" {
  description = "GitHub repository allowed to deploy, as owner/name"
  type        = string
}

variable "environments" {
  type    = list(string)
  default = ["dev", "staging", "prod"]
}

variable "name" {
  description = "Prefix of bucket and repository names (bucket names are global: change it if taken)"
  type        = string
  default     = "teampulse"
}

locals {
  services = ["identity-service", "habit-service", "event-tracking-service", "challenge-service",
  "insight-service", "notification-service", "web-bff"]
}

data "aws_caller_identity" "current" {}

# --- Terraform state, one bucket per environment (envs/<env>/main.tf backend "s3") ------------------------
resource "aws_s3_bucket" "state" {
  for_each = toset(var.environments)
  bucket   = "${var.name}-terraform-state-${each.key}"
}

resource "aws_s3_bucket_versioning" "state" {
  for_each = aws_s3_bucket.state
  bucket   = each.value.id
  versioning_configuration { status = "Enabled" }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "state" {
  for_each = aws_s3_bucket.state
  bucket   = each.value.id
  rule {
    apply_server_side_encryption_by_default { sse_algorithm = "aws:kms" }
  }
}

resource "aws_s3_bucket_public_access_block" "state" {
  for_each                = aws_s3_bucket.state
  bucket                  = each.value.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# --- Lambda artifacts (CI uploads lambdas/<function>/<git-sha>/<function>-lambda.jar) --------------------
resource "aws_s3_bucket" "artifacts" {
  bucket = "${var.name}-artifacts-${data.aws_caller_identity.current.account_id}"
}

resource "aws_s3_bucket_versioning" "artifacts" {
  bucket = aws_s3_bucket.artifacts.id
  versioning_configuration { status = "Enabled" }
}

resource "aws_s3_bucket_public_access_block" "artifacts" {
  bucket                  = aws_s3_bucket.artifacts.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_lifecycle_configuration" "artifacts" {
  bucket = aws_s3_bucket.artifacts.id
  rule {
    id     = "expire-old-builds"
    status = "Enabled"
    filter { prefix = "lambdas/" }
    expiration { days = 180 }
    noncurrent_version_expiration { noncurrent_days = 30 }
  }
}

# --- Container registry: immutable tags (git SHA), scanned on push, old images pruned ---------------------
resource "aws_ecr_repository" "service" {
  for_each             = toset(local.services)
  name                 = "${var.name}/${each.key}"
  image_tag_mutability = "IMMUTABLE"
  image_scanning_configuration { scan_on_push = true }
  encryption_configuration { encryption_type = "KMS" }
}

resource "aws_ecr_lifecycle_policy" "service" {
  for_each   = aws_ecr_repository.service
  repository = each.value.name
  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Keep the 50 most recent images"
      selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 50 }
      action       = { type = "expire" }
    }]
  })
}

# --- GitHub Actions → AWS without long-lived keys ---------------------------------------------------------
resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_policy_document" "trust_ci" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:${var.github_repository}:ref:refs/heads/main"]
    }
  }
}

# CI on main: push images and upload Lambda jars — nothing else
resource "aws_iam_role" "ci" {
  name               = "${var.name}-github-ci"
  assume_role_policy = data.aws_iam_policy_document.trust_ci.json
}

data "aws_iam_policy_document" "ci" {
  statement {
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }
  statement {
    actions = ["ecr:BatchCheckLayerAvailability", "ecr:CompleteLayerUpload", "ecr:InitiateLayerUpload",
    "ecr:PutImage", "ecr:UploadLayerPart", "ecr:BatchGetImage", "ecr:DescribeImages"]
    resources = [for r in aws_ecr_repository.service : r.arn]
  }
  statement {
    actions   = ["s3:PutObject"]
    resources = ["${aws_s3_bucket.artifacts.arn}/lambdas/*"]
  }
}

resource "aws_iam_role_policy" "ci" {
  role   = aws_iam_role.ci.id
  policy = data.aws_iam_policy_document.ci.json
}

# Release per environment: assumed only from the GitHub environment of the same name (configure required
# reviewers there for staging/prod). Terraform creates IAM roles, so this role is broad; its trust is narrow.
data "aws_iam_policy_document" "trust_deploy" {
  for_each = toset(var.environments)
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:${var.github_repository}:environment:${each.key}"]
    }
  }
}

resource "aws_iam_role" "deploy" {
  for_each             = toset(var.environments)
  name                 = "${var.name}-github-deploy-${each.key}"
  assume_role_policy   = data.aws_iam_policy_document.trust_deploy[each.key].json
  max_session_duration = 7200
}

resource "aws_iam_role_policy_attachment" "deploy" {
  for_each   = aws_iam_role.deploy
  role       = each.value.name
  policy_arn = "arn:aws:iam::aws:policy/AdministratorAccess"
}

# Pull-request plans: read-only, from any branch of the repository
data "aws_iam_policy_document" "trust_plan" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    condition {
      test     = "StringLike"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["repo:${var.github_repository}:pull_request"]
    }
  }
}

resource "aws_iam_role" "plan" {
  name               = "${var.name}-github-plan"
  assume_role_policy = data.aws_iam_policy_document.trust_plan.json
}

resource "aws_iam_role_policy_attachment" "plan_read" {
  role       = aws_iam_role.plan.name
  policy_arn = "arn:aws:iam::aws:policy/ReadOnlyAccess"
}

data "aws_iam_policy_document" "plan_state" {
  statement {
    actions   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"] # PutObject/DeleteObject: the plan's lock file
    resources = [for b in aws_s3_bucket.state : "${b.arn}/*"]
  }
  statement {
    actions   = ["s3:ListBucket"]
    resources = [for b in aws_s3_bucket.state : b.arn]
  }
}

resource "aws_iam_role_policy" "plan_state" {
  role   = aws_iam_role.plan.id
  policy = data.aws_iam_policy_document.plan_state.json
}

# --- What to copy into GitHub (Settings → Variables) and envs/<env>/terraform.tfvars ---------------------
output "github_variables" {
  description = "Repository variables for the workflows"
  value = {
    AWS_REGION          = var.region
    AWS_CI_ROLE_ARN     = aws_iam_role.ci.arn
    AWS_PLAN_ROLE_ARN   = aws_iam_role.plan.arn
    ARTIFACT_BUCKET     = aws_s3_bucket.artifacts.bucket
    ECR_REGISTRY        = "${data.aws_caller_identity.current.account_id}.dkr.ecr.${var.region}.amazonaws.com"
    AWS_DEPLOY_ROLE_ARN = { for k, r in aws_iam_role.deploy : k => r.arn } # per GitHub environment
  }
}

output "state_buckets" {
  value = { for k, b in aws_s3_bucket.state : k => b.bucket }
}
