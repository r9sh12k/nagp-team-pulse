output "endpoint" {
  value = aws_db_instance.this.address
}

output "port" {
  value = aws_db_instance.this.port
}

output "security_group_id" {
  value = aws_security_group.this.id
}

output "master_secret_arn" {
  value = aws_db_instance.this.master_user_secret[0].secret_arn
}

output "instance_id" {
  value = aws_db_instance.this.identifier
}

output "bootstrap_sql" {
  description = "Idempotent SQL creating each service's database and users (run by the db-bootstrap task)"
  value       = local_file.bootstrap_sql.content
}
