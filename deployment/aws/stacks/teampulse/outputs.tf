output "cloudfront_distribution_id" {
  value = module.edge.cloudfront_distribution_id
}

output "spa_bucket" {
  value = module.edge.spa_bucket
}

output "cluster_name" {
  value = module.cluster.cluster_name
}

output "migrate_task_definitions" {
  description = "Service -> migration task definition, run by the pipeline before each deployment"
  value       = { for k, s in module.service : k => s.migrate_task_definition_arn if s.migrate_task_definition_arn != null }
}

output "rds_endpoint" {
  value = module.rds.endpoint
}

output "event_bus" {
  value = module.eventing.bus_name
}

# Used by the release pipeline (.github/workflows/release.yml)
output "app_subnet_ids" {
  description = "Private app subnets: where the pipeline runs one-off tasks (DB bootstrap, migrations)"
  value       = module.network.app_subnet_ids
}

output "services" {
  description = "Service -> ECS service name and security group"
  value = { for k, s in module.service : k => {
    service_name      = s.service_name
    security_group_id = s.security_group_id
  } }
}

output "lambda_functions" {
  description = "Function -> Lambda function name (the pipeline moves each one's live alias)"
  value       = { for k, f in module.function : k => f.function_name }
}

output "db_bootstrap" {
  description = "One-off task creating databases, users and their passwords (run before migrations)"
  value = {
    task_definition   = aws_ecs_task_definition.db_bootstrap.arn
    security_group_id = aws_security_group.db_bootstrap.id
  }
}

output "service_security_groups" {
  description = "Service -> security group (migration tasks run with the service's own network access)"
  value       = { for k, s in module.service : k => s.security_group_id }
}
