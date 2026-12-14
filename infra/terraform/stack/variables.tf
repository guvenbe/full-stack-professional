variable "name" {
  description = "Short name of this deployment; prefixes every resource (e.g. fsp-localstack, fsp-prod)."
  type        = string
}

variable "region" {
  description = "AWS region."
  type        = string
}

variable "lab_mode" {
  description = <<-EOT
    true = optimise for fast create/destroy cycles in a lab: buckets/repos are
    force-deleted, secrets are deleted without a recovery window, no final DB
    snapshot, no deletion protection. NEVER true for production.
  EOT
  type        = bool
  default     = false
}

variable "vpc_cidr" {
  description = "VPC CIDR."
  type        = string
  default     = "10.20.0.0/16"
}

variable "rds_engine_version" {
  description = "PostgreSQL version for RDS."
  type        = string
  default     = "17"
}

variable "rds_instance_class" {
  description = "RDS instance class."
  type        = string
  default     = "db.t4g.micro"
}

variable "rds_multi_az" {
  description = "Multi-AZ standby."
  type        = bool
  default     = false
}

variable "rds_require_ssl" {
  description = "Force TLS connections to Postgres."
  type        = bool
  default     = true
}

variable "db_locale" {
  description = "Locale of databases created by Terraform (see modules/db-bootstrap)."
  type        = string
  default     = "en_US.UTF-8"
}

variable "customer_bucket_name" {
  description = "Bucket for profile images (must be globally unique on real AWS)."
  type        = string
}

variable "enable_msk" {
  description = "Create an MSK cluster. When false, kafka_bootstrap_servers must be set."
  type        = bool
  default     = true
}

variable "kafka_bootstrap_servers" {
  description = "Kafka to use when enable_msk = false (e.g. a local Kafka container)."
  type        = string
  default     = ""
}

variable "enable_ecs" {
  description = "Create ECR, ECS cluster/services and the ALB."
  type        = bool
  default     = true
}

variable "ecs_assign_public_ip" {
  description = "Run tasks in public subnets with a public IP (no NAT needed)."
  type        = bool
  default     = false
}

variable "ecs_desired_count" {
  description = "Tasks per service. 0 keeps the services defined but stopped."
  type        = number
  default     = 1
}

variable "image_tag" {
  description = "Image tag deployed to ECS."
  type        = string
  default     = "latest"
}

variable "enable_frontend" {
  description = "Create the S3 static website bucket for the React app."
  type        = bool
  default     = true
}

variable "frontend_bucket_name" {
  description = "Bucket name for the React build."
  type        = string
  default     = ""
}

variable "tags" {
  description = "Tags applied to every resource (on top of the provider default_tags)."
  type        = map(string)
  default     = {}
}
