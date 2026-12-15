output "jwt_secret_arn" {
  description = "ARN of the JWT signing key secret."
  value       = aws_secretsmanager_secret.jwt.arn
}

output "jwt_secret_value" {
  description = "The JWT key itself - only for local runs; sensitive so it is never printed."
  value       = random_password.jwt.result
  sensitive   = true
}

output "parameter_arns" {
  description = "key => ARN of the SSM parameter."
  value       = { for k, p in aws_ssm_parameter.config : k => p.arn }
}

output "parameter_names" {
  description = "key => full SSM parameter name."
  value       = { for k, p in aws_ssm_parameter.config : k => p.name }
}

output "placeholder_secret_arns" {
  description = "key => ARN of each placeholder secret."
  value       = { for k, s in aws_secretsmanager_secret.placeholder : k => s.arn }
}

output "placeholder_secret_names" {
  description = "key => full name of each placeholder secret."
  value       = { for k, s in aws_secretsmanager_secret.placeholder : k => s.name }
}
