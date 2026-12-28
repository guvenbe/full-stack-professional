output "databases" {
  description = "service => database name"
  value       = { for k, v in var.services : k => v.database }
}

output "roles" {
  description = "service => Postgres login role"
  value       = { for k, v in postgresql_role.service : k => v.name }
}

output "secret_arns" {
  description = "service => ARN of its DB credentials secret"
  value       = { for k, v in aws_secretsmanager_secret.service_db : k => v.arn }
}

output "jdbc_urls" {
  description = "service => plain JDBC URL (password comes from the secret)"
  value       = { for k, v in var.services : k => "jdbc:postgresql://${var.db_host}:${var.db_port}/${v.database}" }
}

output "extensions" {
  description = "\"service/extension\" => database it was created in"
  value       = { for k, e in postgresql_extension.this : k => e.database }
}
