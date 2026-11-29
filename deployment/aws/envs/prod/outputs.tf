# Everything the release pipeline needs after `terraform apply` (terraform output -json release)
output "release" {
  value = {
    cluster_name               = module.teampulse.cluster_name
    services                   = module.teampulse.services
    migrate_task_definitions   = module.teampulse.migrate_task_definitions
    db_bootstrap               = module.teampulse.db_bootstrap
    app_subnet_ids             = module.teampulse.app_subnet_ids
    lambda_functions           = module.teampulse.lambda_functions
    spa_bucket                 = module.teampulse.spa_bucket
    cloudfront_distribution_id = module.teampulse.cloudfront_distribution_id
  }
}

# Phase 1 of a release (only one-off tasks and what they need): read before the services roll
output "pre_deploy" {
  value = {
    cluster_name             = module.teampulse.cluster_name
    db_bootstrap             = module.teampulse.db_bootstrap
    migrate_task_definitions = module.teampulse.migrate_task_definitions
    service_security_groups  = module.teampulse.service_security_groups
    app_subnet_ids           = module.teampulse.app_subnet_ids
  }
}
