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
      extensions (optional) = Postgres extensions to create in that database,
                 e.g. ["vector"] for pgvector (created by the admin user,
                 because RDS only lets rds_superuser create most extensions)
  EOT
  type = map(object({
    database   = string
    role       = string
    extensions = optional(list(string), [])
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

variable "admin_role" {
  description = "The user the postgresql provider connects as (RDS master). Needed only when a service lists extensions: it gets CONNECT/CREATE on that database to run CREATE EXTENSION."
  type        = string
  default     = null
}

variable "extension_drop_cascade" {
  description = "DROP EXTENSION ... CASCADE on destroy. Needed once the app has created columns of the extension's types; it drops those columns too, so only for labs."
  type        = bool
  default     = false
}
