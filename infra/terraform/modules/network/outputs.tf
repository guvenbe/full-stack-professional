output "vpc_id" {
  description = "ID of the VPC."
  value       = aws_vpc.this.id
}

output "azs" {
  description = "Availability zones used."
  value       = local.azs
}

output "public_subnet_ids" {
  description = "Public subnets (ALB, NAT)."
  value       = aws_subnet.public[*].id # splat expression: all ids of a counted resource
}

output "private_subnet_ids" {
  description = "Private subnets (ECS tasks, RDS, MSK)."
  value       = aws_subnet.private[*].id
}

output "alb_security_group_id" {
  description = "Security group of the load balancer."
  value       = aws_security_group.alb.id
}

output "app_security_group_id" {
  description = "Security group attached to the application tasks."
  value       = aws_security_group.app.id
}

output "db_security_group_id" {
  description = "Security group attached to RDS."
  value       = aws_security_group.db.id
}

output "kafka_security_group_id" {
  description = "Security group attached to MSK."
  value       = aws_security_group.kafka.id
}

output "app_ingress_sources" {
  description = "app port => security group allowed to reach it (the ALB SG for app_ports, the app SG itself for internal_app_ports)."
  value = merge(
    { for p, r in aws_vpc_security_group_ingress_rule.app_from_alb : p => r.referenced_security_group_id },
    { for p, r in aws_vpc_security_group_ingress_rule.app_internal : p => r.referenced_security_group_id },
  )
}
