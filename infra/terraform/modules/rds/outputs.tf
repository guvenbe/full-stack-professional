output "instance_id" {
  description = "DB instance identifier."
  value       = aws_db_instance.this.identifier
}

output "address" {
  description = "Hostname of the DB endpoint (no port)."
  value       = aws_db_instance.this.address
}

output "port" {
  description = "Port the DB listens on. On LocalStack this is a mapped port (4510-4559), not 5432."
  value       = aws_db_instance.this.port
}

output "endpoint" {
  description = "host:port"
  value       = aws_db_instance.this.endpoint
}

output "db_name" {
  description = "Initial database created by RDS."
  value       = aws_db_instance.this.db_name
}

output "master_username" {
  description = "Master user name."
  value       = aws_db_instance.this.username
}

output "master_user_secret_arn" {
  description = "ARN of the RDS-managed Secrets Manager secret holding the master password."
  value       = aws_db_instance.this.master_user_secret[0].secret_arn
}

output "engine_version_actual" {
  description = "The exact engine version RDS is running (e.g. 17.5 when you asked for 17)."
  value       = aws_db_instance.this.engine_version_actual
}
