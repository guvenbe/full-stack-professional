variable "name" {
  description = "Prefix for resource names; also used as the DB instance identifier."
  type        = string
}

variable "engine_version" {
  description = <<-EOT
    PostgreSQL engine version. A major version only ("17") lets RDS pick the
    newest minor and, with auto_minor_version_upgrade, keep you patched.
  EOT
  type        = string
  default     = "17"
}

variable "instance_class" {
  description = "Instance size. db.t4g.micro is free-tier eligible on real AWS."
  type        = string
  default     = "db.t4g.micro"
}

variable "allocated_storage" {
  description = "Initial storage in GiB."
  type        = number
  default     = 20
}

variable "max_allocated_storage" {
  description = "Upper bound for storage autoscaling in GiB (0 disables autoscaling)."
  type        = number
  default     = 100
}

variable "db_name" {
  description = "Name of the initial database RDS creates for us (the backend's 'customer' db)."
  type        = string
  default     = "customer"
}

variable "master_username" {
  description = "Master (admin) user. Its password is generated and stored by RDS in Secrets Manager."
  type        = string
  default     = "amigoscode"
}

variable "subnet_ids" {
  description = "Private subnets for the DB subnet group (at least 2 AZs)."
  type        = list(string)

  validation {
    condition     = length(var.subnet_ids) >= 2
    error_message = "RDS needs subnets in at least two availability zones."
  }
}

variable "security_group_ids" {
  description = "Security groups attached to the instance (the DB SG from the network module)."
  type        = list(string)
}

variable "multi_az" {
  description = "Standby replica in a second AZ (doubles the cost; recommended for prod)."
  type        = bool
  default     = false
}

variable "backup_retention_days" {
  description = "Automated backup retention (0 disables backups - never do that in prod)."
  type        = number
  default     = 7
}

variable "deletion_protection" {
  description = "Refuse to delete the DB via the API. Turn on for prod."
  type        = bool
  default     = false
}

variable "skip_final_snapshot" {
  description = "Skip the snapshot RDS takes when the instance is destroyed."
  type        = bool
  default     = true
}

variable "require_ssl" {
  description = "Set rds.force_ssl so clients must use TLS."
  type        = bool
  default     = true
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}
