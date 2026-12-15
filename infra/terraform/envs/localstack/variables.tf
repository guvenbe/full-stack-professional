variable "name" {
  description = "Deployment name / resource prefix."
  type        = string
  default     = "fsp-localstack"
}

variable "region" {
  description = "Region LocalStack should pretend to be."
  type        = string
  default     = "eu-west-1"
}

variable "localstack_endpoint" {
  description = "LocalStack edge URL."
  type        = string
  default     = "http://localhost:4566"
}

variable "rds_engine_version" {
  description = "Postgres version (LocalStack 2026.9 offers up to 18.x)."
  type        = string
  default     = "18"
}

variable "enable_msk" {
  description = "MSK needs a LocalStack license that includes the 'kafka' service."
  type        = bool
  default     = false
}

variable "kafka_bootstrap_servers" {
  description = "Fallback Kafka (infra/localstack compose 'kafka' service)."
  type        = string
  default     = "localhost:19092"
}

variable "enable_ecs" {
  description = "Create ECR/ECS/ALB."
  type        = bool
  default     = true
}

variable "ecs_desired_count" {
  description = "Tasks per ECS service. Set 0 when Docker cannot pull the images (e.g. disk full)."
  type        = number
  default     = 1
}

variable "enable_frontend" {
  description = "Create the React website bucket."
  type        = bool
  default     = true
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
