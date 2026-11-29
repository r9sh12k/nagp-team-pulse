# Amazon RDS for PostgreSQL 18, Multi-AZ, in the data subnets (ADR-011): one instance, one logical
# database per service with a *_migrator (DDL) and *_app (DML) user each — created by the bootstrap
# script rendered below and run once by the pipeline's db-bootstrap job. TLS is enforced
# (rds.force_ssl), PITR 14 days, storage autoscaling, Performance Insights, deletion protection.

resource "aws_db_subnet_group" "this" {
  name       = var.name
  subnet_ids = var.data_subnet_ids
  tags       = var.tags
}

# Ingress rules (PostgreSQL from each service's security group) are attached by the caller, so the
# instance does not depend on the services that in turn need its endpoint.
resource "aws_security_group" "this" {
  name_prefix = "${var.name}-rds-"
  description = "PostgreSQL from service security groups only"
  vpc_id      = var.vpc_id
  tags        = var.tags

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_db_parameter_group" "this" {
  name   = "${var.name}-pg18"
  family = "postgres18"

  parameter {
    name  = "rds.force_ssl"
    value = "1"
  }
  parameter {
    name         = "shared_preload_libraries"
    value        = "pg_stat_statements,pg_cron,pg_partman_bgw"
    apply_method = "pending-reboot"
  }
  parameter {
    name  = "log_min_duration_statement"
    value = "500"
  }
  parameter { # per-role statement/lock timeouts are set in the bootstrap script; this is the safety net
    name  = "idle_in_transaction_session_timeout"
    value = "60000"
  }
  tags = var.tags
}

resource "aws_db_instance" "this" {
  identifier                            = var.name
  engine                                = "postgres"
  engine_version                        = var.engine_version
  instance_class                        = var.instance_class
  allocated_storage                     = var.allocated_storage_gb
  max_allocated_storage                 = var.max_allocated_storage_gb
  storage_type                          = "gp3"
  storage_encrypted                     = true
  kms_key_id                            = var.kms_key_arn
  db_subnet_group_name                  = aws_db_subnet_group.this.name
  vpc_security_group_ids                = [aws_security_group.this.id]
  parameter_group_name                  = aws_db_parameter_group.this.name
  multi_az                              = var.multi_az
  publicly_accessible                   = false
  username                              = "tp_admin"
  manage_master_user_password           = true # master secret owned and rotated by RDS in Secrets Manager
  master_user_secret_kms_key_id         = var.kms_key_arn
  backup_retention_period               = 14
  backup_window                         = "01:00-02:00"
  maintenance_window                    = "sun:02:30-sun:03:30"
  copy_tags_to_snapshot                 = true
  deletion_protection                   = var.deletion_protection
  skip_final_snapshot                   = !var.deletion_protection
  final_snapshot_identifier             = var.deletion_protection ? "${var.name}-final" : null
  performance_insights_enabled          = true
  performance_insights_kms_key_id       = var.kms_key_arn
  performance_insights_retention_period = 7
  enabled_cloudwatch_logs_exports       = ["postgresql"]
  auto_minor_version_upgrade            = true
  tags                                  = var.tags
}

# Backups copied to the secondary region (RPO/RTO for region loss, Backend.md §15).
resource "aws_db_instance_automated_backups_replication" "this" {
  count                  = var.backup_replica_kms_key_arn == null ? 0 : 1
  source_db_instance_arn = aws_db_instance.this.arn
  kms_key_id             = var.backup_replica_kms_key_arn
  retention_period       = 14
  provider               = aws.backup
}

# Bootstrap SQL: databases, per-service users and per-role limits (ADR-011). Rendered here so that
# the list of services exists exactly once; executed by the pipeline with the master secret.
resource "local_file" "bootstrap_sql" {
  filename = "${path.root}/generated/${var.name}-bootstrap.sql"
  content = templatefile("${path.module}/bootstrap.sql.tftpl", {
    databases = var.databases
  })
}
