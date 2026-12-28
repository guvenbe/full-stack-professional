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

output "alb_target_ports" {
  description = "service => port the ALB forwards to (the only ports reachable from outside)."
  value       = { for k, tg in aws_lb_target_group.this : k => tg.port }
}

output "alb_path_patterns" {
  description = "service => ALB path patterns."
  value       = { for k, s in var.services : k => s.path_patterns }
}

output "container_ports" {
  description = "service => every port its container listens on (ALB port first, then internal_ports)."
  value       = { for k, s in var.services : k => concat([s.port], s.internal_ports) }
}

output "discovery_namespace" {
  description = "Cloud Map private DNS namespace (null when no service is discoverable)."
  value       = one(aws_service_discovery_private_dns_namespace.this[*].name)
}
