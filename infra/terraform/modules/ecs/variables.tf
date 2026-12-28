variable "name" {
  description = "Prefix for cluster, ALB, roles, log groups."
  type        = string
}

variable "region" {
  description = "AWS region (for the awslogs log driver)."
  type        = string
}

variable "vpc_id" {
  description = "VPC of the ALB target groups."
  type        = string
}

variable "public_subnet_ids" {
  description = "Subnets of the internet-facing ALB."
  type        = list(string)
}

variable "task_subnet_ids" {
  description = "Subnets the Fargate tasks run in (private subnets in a real setup)."
  type        = list(string)
}

variable "assign_public_ip" {
  description = "Give tasks a public IP. Needed in public subnets without NAT/VPC endpoints to pull images."
  type        = bool
  default     = false
}

variable "alb_security_group_id" {
  description = "Security group of the ALB."
  type        = string
}

variable "app_security_group_id" {
  description = "Security group of the tasks."
  type        = string
}

variable "services" {
  description = <<-EOT
    One entry per Spring Boot service.
      repository     : ECR repository name, e.g. "amigoscode/amigoscode-api"
      image_tag      : tag to deploy
      port           : container port
      path_patterns  : ALB path patterns routed to this service (max 5 per rule)
      priority       : listener rule priority (lower wins)
      health_path    : HTTP health check path
      cpu / memory   : Fargate size (256/512 = 0.25 vCPU / 0.5 GB ...)
      desired_count  : number of tasks
      task_role_arn  : IAM role the application runs as (null = no task role:
                       the app makes no AWS calls itself)
      environment    : plain env vars
      secrets        : env var => Secrets Manager ARN (optionally ARN:json-key::)
      internal_ports : extra container ports, NOT routed by the ALB (e.g. gRPC)
      discoverable   : register in Cloud Map as <key>.<name>.internal
      health_check_grace_period_seconds : how long ECS ignores failing ALB
                       health checks after a task starts
  EOT
  type = map(object({
    repository    = string
    image_tag     = optional(string, "latest")
    port          = number
    path_patterns = list(string)
    priority      = number
    health_path   = optional(string, "/actuator/health")
    cpu           = optional(number, 512)
    memory        = optional(number, 1024)
    desired_count = optional(number, 1)
    task_role_arn = optional(string)
    environment   = optional(map(string), {})
    secrets       = optional(map(string), {})

    internal_ports                    = optional(list(number), [])
    discoverable                      = optional(bool, false)
    health_check_grace_period_seconds = optional(number, 120)
  }))
}

variable "log_retention_days" {
  description = "CloudWatch log retention."
  type        = number
  default     = 7
}

variable "force_delete_repositories" {
  description = "Delete ECR repos even if they contain images (labs only)."
  type        = bool
  default     = false
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}

variable "alb_idle_timeout" {
  description = "ALB idle timeout in seconds. null = provider/AWS default (60). Raise it for streams that may stay silent longer."
  type        = number
  default     = null
}
