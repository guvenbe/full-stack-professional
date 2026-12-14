variable "name" {
  description = "Prefix for secret names, e.g. \"fsp-localstack\"."
  type        = string
}

variable "db_host" {
  description = "Hostname of the RDS instance (written into the app secrets)."
  type        = string
}

variable "db_port" {
  description = "Port of the RDS instance."
  type        = number
}

variable "initial_database" {
  description = "Database RDS already created (db_name). Terraform must NOT create it again."
  type        = string
  default     = "customer"
}

variable "services" {
  description = <<-EOT
    One entry per application. Each gets its own login role, its own database
    (unless it is the initial one) and its own Secrets Manager secret.
      key      = service name (used in secret names)
      database = database the service owns
      role     = Postgres login role for the service
  EOT
  type = map(object({
    database = string
    role     = string
  }))
}

variable "db_locale" {
  description = "Collation/ctype of created databases. RDS has en_US.UTF-8; LocalStack's Postgres only C/C.UTF-8."
  type        = string
  default     = "en_US.UTF-8"
}

variable "secret_recovery_window_days" {
  description = "Days a deleted secret stays recoverable. 0 = delete immediately (handy for labs)."
  type        = number
  default     = 7
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}
