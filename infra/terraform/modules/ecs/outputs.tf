output "cluster_name" {
  description = "ECS cluster name."
  value       = aws_ecs_cluster.this.name
}

output "repository_urls" {
  description = "service => ECR repository URL (docker tag/push target)."
  value       = { for k, r in aws_ecr_repository.this : k => r.repository_url }
}

output "alb_dns_name" {
  description = "DNS name of the load balancer."
  value       = aws_lb.this.dns_name
}

output "service_names" {
  description = "ECS service names."
  value       = [for s in aws_ecs_service.this : s.name]
}

output "log_groups" {
  description = "service => CloudWatch log group."
  value       = { for k, g in aws_cloudwatch_log_group.service : k => g.name }
}
