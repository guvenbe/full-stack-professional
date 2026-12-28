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

# ---- Optional services (off by default: the default plan is unchanged) ------
variable "enable_assistant" {
  description = "Deploy assistant-service (database \"assistant\" + pgvector, ECS service, Anthropic key secret). E.g. TF_VAR_enable_assistant=true."
  type        = bool
  default     = false
}

variable "enable_pgvector_extension" {
  description = "With enable_assistant: CREATE EXTENSION vector via Terraform. Set false if the Postgres server has no pgvector."
  type        = bool
  default     = true
}

variable "enable_realtime" {
  description = "Deploy event-gateway + event-analytics (Rust). E.g. TF_VAR_enable_realtime=true."
  type        = bool
  default     = false
}
