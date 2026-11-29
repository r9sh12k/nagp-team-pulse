# The whole TeamPulse platform for one environment (ADR-028). Environments differ only in variables
# (sizes, AZs, NAT, deletion protection), so dev/staging/prod cannot drift structurally.

terraform {
  required_providers {
    aws = {
      source                = "hashicorp/aws"
      configuration_aliases = [aws.us_east_1, aws.backup]
    }
  }
}

data "aws_region" "current" {}

data "aws_caller_identity" "current" {}

locals {
  name   = "teampulse-${var.environment}"
  prefix = "tp-${var.environment}"
  tags   = merge(var.tags, { Project = "teampulse", Environment = var.environment, ManagedBy = "terraform" })

  # Services (Backend.md §3.2). db = logical database; public = ALB path patterns (ADR-009);
  # produces = writes to the outbox and publishes on the bus; table = DynamoDB table it reads.
  services = {
    web-bff                = { db = "bff", public = ["/api/*", "/bff/*"], priority = 20, consumes = false, produces = false, table = null, min = 3 }
    identity-service       = { db = "identity", public = ["/auth/*", "/.well-known/*"], priority = 10, consumes = true, produces = true, table = null, min = 3 }
    habit-service          = { db = "habit", public = null, priority = null, consumes = true, produces = true, table = null, min = 2 }
    event-tracking-service = { db = "tracking", public = null, priority = null, consumes = true, produces = true, table = "tp-streaks", min = 2 }
    challenge-service      = { db = "challenge", public = null, priority = null, consumes = true, produces = true, table = "tp-challenge", min = 2 }
    insight-service        = { db = null, public = null, priority = null, consumes = false, produces = false, table = "tp-insights", min = 2 }
    notification-service   = { db = "notification", public = null, priority = null, consumes = true, produces = true, table = null, min = 2 }
  }

  routing = yamldecode(file(var.routing_file))
  lambdas = { for name, c in local.routing.consumers : name => c if c.kind == "lambda" }

  # Which table each Lambda owns (ADR-014: each function writes only its context's table).
  lambda_tables = {
    streak-calculator  = "tp-streaks"
    challenge-progress = "tp-challenge"
    badge-evaluator    = "tp-challenge"
    insight-aggregator = "tp-insights"
  }

  tables = {
    tp-streaks  = []
    tp-insights = []
    tp-challenge = [{
      name               = "GSI1", hash_key = "GSI1PK", hash_key_type = "S", range_key = "GSI1SK", range_key_type = "N",
      non_key_attributes = ["alias", "points"]
    }]
  }

  # Secrets whose values are set out of band (never in state or code, ADR-024).
  secret_names = toset([
    "origin-header", "auth-signing-keys", "bff-client", "bootstrap-admin-password", "participant-hmac",
    "client-event-tracking-service", "client-insight-service",
  ])
}

# --- Keys and secrets ----------------------------------------------------------------------------

resource "aws_kms_key" "platform" {
  description             = "${local.name} data at rest (RDS, DynamoDB, SQS, EventBridge, logs, secrets)"
  enable_key_rotation     = true
  deletion_window_in_days = 30
  tags                    = local.tags
}

resource "aws_kms_alias" "platform" {
  name          = "alias/${local.name}"
  target_key_id = aws_kms_key.platform.key_id
}

resource "aws_secretsmanager_secret" "app" {
  for_each   = local.secret_names
  name       = "${local.name}/${each.key}"
  kms_key_id = aws_kms_key.platform.arn
  tags       = local.tags
}

resource "aws_secretsmanager_secret" "db" {
  for_each   = toset(flatten([for s in values(local.services) : s.db == null ? [] : ["${s.db}-app", "${s.db}-migrator"]]))
  name       = "${local.name}/db/${each.key}"
  kms_key_id = aws_kms_key.platform.arn
  tags       = local.tags
}

data "aws_secretsmanager_secret_version" "origin_header" {
  secret_id = aws_secretsmanager_secret.app["origin-header"].id
}

# --- Network, edge, cluster ----------------------------------------------------------------------

module "network" {
  source                     = "../../modules/network"
  name                       = local.name
  cidr_block                 = var.vpc_cidr
  az_count                   = var.az_count
  single_nat_gateway         = var.single_nat_gateway
  enable_interface_endpoints = var.enable_interface_endpoints
  tags                       = local.tags
}

module "edge" {
  source = "../../modules/edge"
  providers = {
    aws           = aws
    aws.us_east_1 = aws.us_east_1
  }
  name                       = local.name
  domain_name                = var.domain_name
  hosted_zone_id             = var.hosted_zone_id
  vpc_id                     = module.network.vpc_id
  vpc_cidr                   = module.network.vpc_cidr
  public_subnet_ids          = module.network.public_subnet_ids
  alb_certificate_arn        = var.alb_certificate_arn
  alb_origin_domain          = var.alb_origin_domain
  cloudfront_certificate_arn = var.cloudfront_certificate_arn
  origin_secret              = data.aws_secretsmanager_secret_version.origin_header.secret_string
  deletion_protection        = var.deletion_protection
  tags                       = local.tags
}

module "cluster" {
  source    = "../../modules/ecs-cluster"
  name      = local.name
  namespace = "teampulse.local"
  tags      = local.tags
}

module "observability" {
  source             = "../../modules/observability"
  name               = local.name
  region             = data.aws_region.current.region
  alb_arn_suffix     = module.edge.alb_arn_suffix
  queue_names        = values(module.eventing.queue_names)
  kms_key_arn        = aws_kms_key.platform.arn
  page_emails        = var.page_emails
  budget_emails      = var.budget_emails
  monthly_budget_usd = var.monthly_budget_usd
  tags               = local.tags
}

# --- Data ----------------------------------------------------------------------------------------

module "rds" {
  source = "../../modules/rds"
  providers = {
    aws        = aws
    aws.backup = aws.backup
  }
  name                       = local.name
  vpc_id                     = module.network.vpc_id
  data_subnet_ids            = module.network.data_subnet_ids
  databases                  = sort([for s in values(local.services) : s.db if s.db != null])
  instance_class             = var.db_instance_class
  allocated_storage_gb       = var.db_allocated_storage_gb
  multi_az                   = var.db_multi_az
  kms_key_arn                = aws_kms_key.platform.arn
  backup_replica_kms_key_arn = var.backup_replica_kms_key_arn
  deletion_protection        = var.deletion_protection
  tags                       = local.tags
}

resource "aws_vpc_security_group_ingress_rule" "rds_from_service" {
  for_each                     = { for k, v in local.services : k => v if v.db != null }
  security_group_id            = module.rds.security_group_id
  referenced_security_group_id = module.service[each.key].security_group_id
  from_port                    = 5432
  to_port                      = 5432
  ip_protocol                  = "tcp"
  description                  = "PostgreSQL from ${each.key}"
}

module "table" {
  source                   = "../../modules/dynamodb"
  for_each                 = local.tables
  name                     = "${each.key}-${var.environment}"
  global_secondary_indexes = each.value
  kms_key_arn              = aws_kms_key.platform.arn
  deletion_protection      = var.deletion_protection
  alarm_topic_arns         = [module.observability.ticket_topic_arn]
  tags                     = local.tags
}

# --- Eventing and email --------------------------------------------------------------------------

module "eventing" {
  source          = "../../modules/eventing"
  name_prefix     = local.prefix
  routing_file    = var.routing_file
  kms_key_arn     = aws_kms_key.platform.arn
  page_topic_arns = var.environment == "prod" ? [module.observability.page_topic_arn] : [module.observability.ticket_topic_arn]
  tags            = local.tags
}

module "ses" {
  source                 = "../../modules/ses"
  name                   = local.name
  region                 = data.aws_region.current.region
  sending_domain         = "mail.${var.domain_name}"
  hosted_zone_id         = var.hosted_zone_id
  configuration_set_name = local.name
  dmarc_report_address   = var.dmarc_report_address
  kms_key_arn            = aws_kms_key.platform.arn
  tags                   = local.tags
}

# --- Services ------------------------------------------------------------------------------------

data "aws_iam_policy_document" "service" {
  for_each = local.services

  statement {
    sid       = "Kms"
    actions   = ["kms:Decrypt", "kms:GenerateDataKey"]
    resources = [aws_kms_key.platform.arn]
  }

  dynamic "statement" {
    for_each = each.value.consumes ? [1] : []
    content {
      sid       = "ConsumeOwnQueue"
      actions   = ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:GetQueueAttributes", "sqs:GetQueueUrl", "sqs:ChangeMessageVisibility"]
      resources = [module.eventing.queue_arns[each.key]]
    }
  }

  dynamic "statement" {
    for_each = each.value.produces ? [1] : []
    content {
      sid       = "PublishOnBus"
      actions   = ["events:PutEvents"]
      resources = [module.eventing.bus_arn]
    }
  }

  dynamic "statement" {
    for_each = each.value.table == null ? [] : [1]
    content {
      sid       = "ReadOwnContextTable"
      actions   = ["dynamodb:GetItem", "dynamodb:BatchGetItem", "dynamodb:Query"]
      resources = [module.table[each.value.table].arn, "${module.table[each.value.table].arn}/index/*"]
    }
  }

  dynamic "statement" {
    for_each = each.key == "notification-service" ? [1] : []
    content {
      sid       = "SendEmailAndFeedback"
      actions   = ["ses:SendEmail"]
      resources = [module.ses.identity_arn, "arn:aws:ses:${data.aws_region.current.region}:${data.aws_caller_identity.current.account_id}:configuration-set/${module.ses.configuration_set_name}"]
    }
  }

  dynamic "statement" {
    for_each = each.key == "notification-service" ? [1] : []
    content {
      sid       = "SesFeedbackQueue"
      actions   = ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:GetQueueAttributes", "sqs:GetQueueUrl"]
      resources = [module.ses.feedback_queue_arn]
    }
  }
}

module "service" {
  source   = "../../modules/ecs-service"
  for_each = local.services

  name                = each.key
  cluster_id          = module.cluster.cluster_id
  cluster_name        = module.cluster.cluster_name
  namespace_arn       = module.cluster.namespace_arn
  image               = "${var.ecr_registry}/teampulse/${each.key}@${var.image_digests[each.key]}"
  # Production minimums per service, raised to the floor and limited by the cap (dev: one task each)
  min_tasks           = min(max(each.value.min, var.min_tasks_floor), var.min_tasks_cap)
  max_tasks           = var.max_tasks
  vpc_id              = module.network.vpc_id
  subnet_ids          = module.network.app_subnet_ids
  secrets_kms_key_arn = aws_kms_key.platform.arn
  task_policy_json    = data.aws_iam_policy_document.service[each.key].json
  alarm_topic_arns    = [module.observability.page_topic_arn]

  # The ALB reaches public services; the BFF (via Service Connect) reaches every service.
  ingress_security_group_ids = each.value.public != null ? [module.edge.alb_security_group_id] : []

  alb = each.value.public == null ? null : {
    listener_arn  = module.edge.https_listener_arn
    priority      = each.value.priority
    path_patterns = each.value.public
  }
  origin_secret = each.value.public == null ? null : data.aws_secretsmanager_secret_version.origin_header.secret_string

  environment = merge(
    {
      TP_ENV            = var.environment
      TP_AUTH_ISSUER    = "https://${var.domain_name}"
      TP_PUBLIC_ORIGIN  = "https://${var.domain_name}"
      TP_EVENTS_QUEUE   = each.value.consumes ? module.eventing.queue_names[each.key] : ""
      AWS_REGION        = data.aws_region.current.region
      TP_TRACE_SAMPLING = var.environment == "prod" ? "0.1" : "1.0"
    },
    each.value.db == null ? {} : {
      TP_DB_URL  = "jdbc:postgresql://${module.rds.endpoint}:${module.rds.port}/${each.value.db}_db?sslmode=verify-full"
      TP_DB_USER = "${each.value.db}_app"
    },
    each.value.table == null ? {} : {
      TP_STREAKS_TABLE   = "${each.value.table}-${var.environment}"
      TP_CHALLENGE_TABLE = "${each.value.table}-${var.environment}"
      TP_INSIGHTS_TABLE  = "${each.value.table}-${var.environment}"
    },
    each.key == "identity-service" ? {
      # Email + password is the only sign-in method (ADR-005, amended)
      TP_BOOTSTRAP_ENABLED     = tostring(var.bootstrap_admin_email != "")
      TP_BOOTSTRAP_ADMIN_EMAIL = var.bootstrap_admin_email
    } : {},
    each.key == "notification-service" ? {
      TP_SES_CONFIGURATION_SET = module.ses.configuration_set_name
      TP_SES_FEEDBACK_QUEUE    = module.ses.feedback_queue_name
      TP_EMAIL_FROM            = "TeamPulse <no-reply@mail.${var.domain_name}>"
    } : {},
  )

  secrets = merge(
    each.value.db == null ? {} : { TP_DB_PASSWORD = aws_secretsmanager_secret.db["${each.value.db}-app"].arn },
    each.key == "identity-service" ? {
      TP_AUTH_SIGNING_KEYS            = aws_secretsmanager_secret.app["auth-signing-keys"].arn
      TP_BFF_CLIENT_SECRET            = aws_secretsmanager_secret.app["bff-client"].arn
      TP_BOOTSTRAP_ADMIN_PASSWORD     = aws_secretsmanager_secret.app["bootstrap-admin-password"].arn
      TP_CLIENT_SECRET_EVENT_TRACKING = aws_secretsmanager_secret.app["client-event-tracking-service"].arn
      TP_CLIENT_SECRET_INSIGHT        = aws_secretsmanager_secret.app["client-insight-service"].arn
    } : {},
    each.key == "web-bff" ? { TP_BFF_CLIENT_SECRET = aws_secretsmanager_secret.app["bff-client"].arn } : {},
    each.key == "event-tracking-service" ? { TP_CLIENT_SECRET = aws_secretsmanager_secret.app["client-event-tracking-service"].arn } : {},
    each.key == "insight-service" ? { TP_CLIENT_SECRET = aws_secretsmanager_secret.app["client-insight-service"].arn } : {},
  )

  migrator_secrets = each.value.db == null ? null : {
    TP_DB_MIGRATOR_PASSWORD = aws_secretsmanager_secret.db["${each.value.db}-migrator"].arn
  }
  tags = local.tags
}

# Internal services accept calls from the BFF and from each other through Service Connect.
resource "aws_vpc_security_group_ingress_rule" "internal" {
  for_each                     = { for k, v in local.services : k => v if k != "web-bff" }
  security_group_id            = module.service[each.key].security_group_id
  referenced_security_group_id = module.service["web-bff"].security_group_id
  from_port                    = 8080
  to_port                      = 8080
  ip_protocol                  = "tcp"
  description                  = "From web-bff"
}

resource "aws_vpc_security_group_ingress_rule" "service_to_service" {
  for_each = {
    "habit-from-tracking"     = { target = "habit-service", source = "event-tracking-service" }
    "tracking-from-insight"   = { target = "event-tracking-service", source = "insight-service" }
    "identity-from-tracking"  = { target = "identity-service", source = "event-tracking-service" }
    "identity-from-insight"   = { target = "identity-service", source = "insight-service" }
    "identity-from-habit"     = { target = "identity-service", source = "habit-service" }
    "identity-from-challenge" = { target = "identity-service", source = "challenge-service" }
    "identity-from-notify"    = { target = "identity-service", source = "notification-service" }
  }
  security_group_id            = module.service[each.value.target].security_group_id
  referenced_security_group_id = module.service[each.value.source].security_group_id
  from_port                    = 8080
  to_port                      = 8080
  ip_protocol                  = "tcp"
  description                  = "${each.value.source} -> ${each.value.target} (JWKS, tokens, internal API)"
}

# --- Lambdas -------------------------------------------------------------------------------------

module "function" {
  source   = "../../modules/lambda"
  for_each = local.lambdas

  name            = "${local.prefix}-${each.key}"
  handler         = each.value.handler
  artifact_bucket = var.artifact_bucket
  artifact_key    = "lambdas/${each.value.artifact}/${var.lambda_artifact_versions[each.key]}/${each.value.artifact}-lambda.jar"
  queue_arn       = module.eventing.queue_arns[each.key]
  table_arn       = module.table[local.lambda_tables[each.key]].arn
  event_bus_arn   = module.eventing.bus_arn
  kms_key_arn     = aws_kms_key.platform.arn
  secret_arns     = each.key == "insight-aggregator" ? [aws_secretsmanager_secret.app["participant-hmac"].arn] : []
  environment = merge(
    {
      TP_EVENT_BUS       = module.eventing.bus_name
      TP_VERSION         = var.lambda_artifact_versions[each.key]
      TP_STREAKS_TABLE   = module.table["tp-streaks"].name
      TP_CHALLENGE_TABLE = module.table["tp-challenge"].name
      TP_INSIGHTS_TABLE  = module.table["tp-insights"].name
    },
    # Resolved lazily on first use (never during SnapStart init, so it is not in the snapshot).
    each.key == "insight-aggregator" ? { TP_PARTICIPANT_HMAC_KEY_SECRET = aws_secretsmanager_secret.app["participant-hmac"].arn } : {},
  )
  alarm_topic_arns = [module.observability.ticket_topic_arn]
  tags             = local.tags
}
