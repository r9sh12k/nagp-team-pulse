output "security_group_id" {
  value = aws_security_group.this.id
}

output "task_role_arn" {
  value = aws_iam_role.task.arn
}

output "task_role_name" {
  value = aws_iam_role.task.name
}

output "service_name" {
  value = aws_ecs_service.this.name
}

output "migrate_task_definition_arn" {
  value = try(aws_ecs_task_definition.migrate[0].arn, null)
}

output "log_group_name" {
  value = aws_cloudwatch_log_group.this.name
}
