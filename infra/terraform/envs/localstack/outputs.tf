# Root outputs are what `terraform output` prints. Re-export what the scripts need.
output "rds_endpoint" {
  description = "RDS host:port (LocalStack maps Postgres to a port in 4510-4559)."
  value       = module.stack.rds_endpoint
}

output "rds_address" {
  description = "RDS hostname."
  value       = module.stack.rds_address
}

output "rds_port" {
  description = "RDS port."
  value       = module.stack.rds_port
}

output "rds_engine_version" {
  description = "Exact Postgres version."
  value       = module.stack.rds_engine_version
}

output "rds_master_secret_arn" {
  description = "RDS-managed master password secret."
  value       = module.stack.rds_master_secret_arn
}

output "db_secret_arns" {
  description = "service => DB credentials secret."
  value       = module.stack.db_secret_arns
}

output "jdbc_urls" {
  description = "service => JDBC URL."
  value       = module.stack.jdbc_urls
}

output "db_roles" {
  description = "service => Postgres role."
  value       = module.stack.db_roles
}

output "jwt_secret_arn" {
  description = "JWT secret ARN."
  value       = module.stack.jwt_secret_arn
}

output "ssm_parameters" {
  description = "SSM parameter names."
  value       = module.stack.ssm_parameters
}

output "customer_bucket" {
  description = "Profile image bucket."
  value       = module.stack.customer_bucket
}

output "task_role_arns" {
  description = "IAM task roles."
  value       = module.stack.task_role_arns
}

output "kafka_bootstrap_servers" {
  description = "Kafka bootstrap servers."
  value       = module.stack.kafka_bootstrap_servers
}

output "alb_dns_name" {
  description = "ALB DNS name."
  value       = module.stack.alb_dns_name
}

output "ecr_repository_urls" {
  description = "ECR repository URLs."
  value       = module.stack.ecr_repository_urls
}

output "ecs_cluster_name" {
  description = "ECS cluster."
  value       = module.stack.ecs_cluster_name
}

output "frontend_bucket" {
  description = "React build bucket."
  value       = module.stack.frontend_bucket
}

output "frontend_website_endpoint" {
  description = "S3 website endpoint."
  value       = module.stack.frontend_website_endpoint
}

output "anthropic_api_key_secret_name" {
  description = "Set the real key with put-secret-value (null unless enable_assistant)."
  value       = module.stack.anthropic_api_key_secret_name
}

output "db_extensions" {
  description = "Postgres extensions created by Terraform."
  value       = module.stack.db_extensions
}

output "service_discovery_namespace" {
  description = "Cloud Map namespace (null unless enable_realtime)."
  value       = module.stack.service_discovery_namespace
}
