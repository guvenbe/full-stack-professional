output "vpc_id" {
  description = "VPC ID."
  value       = module.network.vpc_id
}

output "rds_endpoint" {
  description = "RDS host:port."
  value       = module.rds.endpoint
}

output "rds_address" {
  description = "RDS hostname."
  value       = module.rds.address
}

output "rds_port" {
  description = "RDS port."
  value       = module.rds.port
}

output "rds_engine_version" {
  description = "Exact Postgres version running."
  value       = module.rds.engine_version_actual
}

output "rds_master_username" {
  description = "Master user."
  value       = module.rds.master_username
}

output "rds_master_secret_arn" {
  description = "RDS-managed secret with the master password."
  value       = module.rds.master_user_secret_arn
}

output "db_secret_arns" {
  description = "service => DB credentials secret ARN."
  value       = module.db_bootstrap.secret_arns
}

output "jdbc_urls" {
  description = "service => JDBC URL."
  value       = module.db_bootstrap.jdbc_urls
}

output "db_roles" {
  description = "service => Postgres role."
  value       = module.db_bootstrap.roles
}

output "jwt_secret_arn" {
  description = "JWT secret ARN."
  value       = module.secrets.jwt_secret_arn
}

output "jwt_secret_value" {
  description = "JWT key (sensitive)."
  value       = module.secrets.jwt_secret_value
  sensitive   = true
}

output "ssm_parameters" {
  description = "key => SSM parameter name."
  value       = module.secrets.parameter_names
}

output "customer_bucket" {
  description = "Profile image bucket."
  value       = module.s3.bucket_name
}

output "task_role_arns" {
  description = "service => IAM task role."
  value       = module.iam.task_role_arns
}

output "kafka_bootstrap_servers" {
  description = "Kafka bootstrap string handed to the apps."
  value       = local.kafka_bootstrap
}

# one() turns a 0-or-1 element list into the element or null - perfect for count-ed modules
output "alb_dns_name" {
  description = "ALB DNS name (null when ECS is disabled)."
  value       = one(module.ecs[*].alb_dns_name)
}

output "ecr_repository_urls" {
  description = "service => ECR repository URL."
  value       = one(module.ecs[*].repository_urls)
}

output "ecs_cluster_name" {
  description = "ECS cluster."
  value       = one(module.ecs[*].cluster_name)
}

output "frontend_bucket" {
  description = "React build bucket."
  value       = one(module.frontend[*].bucket_name)
}

output "frontend_website_endpoint" {
  description = "S3 website endpoint."
  value       = one(module.frontend[*].website_endpoint)
}

output "anthropic_api_key_secret_name" {
  description = "Secret to fill with `aws secretsmanager put-secret-value` (null unless enable_assistant)."
  value       = try(module.secrets.placeholder_secret_names["anthropic-api-key"], null)
}

output "db_extensions" {
  description = "\"service/extension\" => database (e.g. assistant/vector)."
  value       = module.db_bootstrap.extensions
}

output "service_discovery_namespace" {
  description = "Cloud Map namespace for internal service-to-service calls (null unless a service is discoverable)."
  value       = one(module.ecs[*].discovery_namespace)
}
