output "alb_dns_name" {
  description = "Point a Route 53 alias / CNAME at this."
  value       = module.stack.alb_dns_name
}

output "rds_endpoint" {
  description = "RDS endpoint."
  value       = module.stack.rds_endpoint
}

output "ecr_repository_urls" {
  description = "Push images here."
  value       = module.stack.ecr_repository_urls
}

output "anthropic_api_key_secret_name" {
  description = "Set the real key with put-secret-value (null unless enable_assistant)."
  value       = module.stack.anthropic_api_key_secret_name
}
