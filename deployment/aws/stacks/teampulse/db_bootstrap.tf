# One-off "db-bootstrap" task (ADR-011): creates each service's database and its *_migrator / *_app users with the
# RDS master secret, then sets their passwords from Secrets Manager. Idempotent: the release pipeline runs it on
# every deployment, before the migrations. It runs inside the app subnets — RDS is never reachable from outside.

resource "aws_cloudwatch_log_group" "db_bootstrap" {
  name              = "/ecs/${local.name}/db-bootstrap"
  retention_in_days = 30
  kms_key_id        = aws_kms_key.platform.arn
  tags              = local.tags
}

data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "db_bootstrap_execution" {
  name               = "${local.name}-db-bootstrap-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
  tags               = local.tags
}

resource "aws_iam_role_policy_attachment" "db_bootstrap_execution" {
  role       = aws_iam_role.db_bootstrap_execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

data "aws_iam_policy_document" "db_bootstrap_secrets" {
  statement {
    actions   = ["secretsmanager:GetSecretValue"]
    resources = concat([module.rds.master_secret_arn], [for s in aws_secretsmanager_secret.db : s.arn])
  }
  statement {
    actions   = ["kms:Decrypt"]
    resources = [aws_kms_key.platform.arn]
  }
}

resource "aws_iam_role_policy" "db_bootstrap_secrets" {
  role   = aws_iam_role.db_bootstrap_execution.id
  policy = data.aws_iam_policy_document.db_bootstrap_secrets.json
}

resource "aws_security_group" "db_bootstrap" {
  name_prefix = "${local.name}-db-bootstrap-"
  description = "One-off DB bootstrap task: PostgreSQL to RDS, HTTPS for the image and logs"
  vpc_id      = module.network.vpc_id
  tags        = local.tags
}

resource "aws_vpc_security_group_egress_rule" "db_bootstrap_rds" {
  security_group_id            = aws_security_group.db_bootstrap.id
  referenced_security_group_id = module.rds.security_group_id
  from_port                    = 5432
  to_port                      = 5432
  ip_protocol                  = "tcp"
}

resource "aws_vpc_security_group_egress_rule" "db_bootstrap_https" {
  security_group_id = aws_security_group.db_bootstrap.id
  cidr_ipv4         = "0.0.0.0/0"
  from_port         = 443
  to_port           = 443
  ip_protocol       = "tcp"
}

resource "aws_vpc_security_group_ingress_rule" "rds_from_db_bootstrap" {
  security_group_id            = module.rds.security_group_id
  referenced_security_group_id = aws_security_group.db_bootstrap.id
  from_port                    = 5432
  to_port                      = 5432
  ip_protocol                  = "tcp"
}

locals {
  db_names = sort([for s in values(local.services) : s.db if s.db != null])
  # Secrets become environment variables of the task (never part of the task definition itself)
  db_bootstrap_secrets = concat(
    [{ name = "PGPASSWORD", valueFrom = "${module.rds.master_secret_arn}:password::" }],
    flatten([for db in local.db_names : [
      { name = "PW_${upper(db)}_APP", valueFrom = aws_secretsmanager_secret.db["${db}-app"].arn },
      { name = "PW_${upper(db)}_MIGRATOR", valueFrom = aws_secretsmanager_secret.db["${db}-migrator"].arn },
    ]])
  )
  # psql variables (:'pw', expanded only in psql's input, not in -c) quote the passwords: no secret is ever
  # interpolated into SQL text
  db_bootstrap_script = join("\n", concat(
    ["set -eu", "echo \"$BOOTSTRAP_SQL\" | base64 -d > /tmp/bootstrap.sql", "psql -v ON_ERROR_STOP=1 -f /tmp/bootstrap.sql"],
    flatten([for db in local.db_names : [
      "echo \"ALTER ROLE ${db}_app PASSWORD :'pw';\" | psql -q -v ON_ERROR_STOP=1 -v pw=\"$PW_${upper(db)}_APP\"",
      "echo \"ALTER ROLE ${db}_migrator PASSWORD :'pw';\" | psql -q -v ON_ERROR_STOP=1 -v pw=\"$PW_${upper(db)}_MIGRATOR\"",
    ]]),
    ["echo 'db-bootstrap: databases, users and passwords are in place'"]
  ))
}

resource "aws_ecs_task_definition" "db_bootstrap" {
  family                   = "${local.name}-db-bootstrap"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = 256
  memory                   = 512
  execution_role_arn       = aws_iam_role.db_bootstrap_execution.arn
  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "ARM64"
  }
  container_definitions = jsonencode([{
    name      = "db-bootstrap"
    image     = "public.ecr.aws/docker/library/postgres:18-alpine"
    essential = true
    command   = ["sh", "-c", local.db_bootstrap_script]
    environment = [
      { name = "PGHOST", value = module.rds.endpoint },
      { name = "PGPORT", value = tostring(module.rds.port) },
      { name = "PGUSER", value = "tp_admin" },
      { name = "PGDATABASE", value = "postgres" },
      { name = "PGSSLMODE", value = "require" },
      { name = "BOOTSTRAP_SQL", value = base64encode(module.rds.bootstrap_sql) },
    ]
    secrets = local.db_bootstrap_secrets
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.db_bootstrap.name
        awslogs-region        = data.aws_region.current.region
        awslogs-stream-prefix = "db-bootstrap"
      }
    }
  }])
  tags = local.tags
}
