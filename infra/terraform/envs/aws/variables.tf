variable "environment" {
  description = "Environment name (dev, staging, prod)."
  type        = string
  default     = "prod"
}

variable "region" {
  description = "AWS region."
  type        = string
  default     = "eu-west-1"
}

variable "customer_bucket_name" {
  description = "Globally unique bucket name for profile images."
  type        = string
}

variable "image_tag" {
  description = "Image tag to deploy (use a git SHA, not latest)."
  type        = string
}

variable "postgres_host_override" {
  description = "Host for the postgresql provider when tunnelling (e.g. localhost)."
  type        = string
  default     = ""
}
