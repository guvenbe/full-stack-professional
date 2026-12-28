variable "name" {
  description = "Prefix for secret and parameter names, e.g. \"fsp-localstack\"."
  type        = string
}

variable "jwt_secret_length" {
  description = "Length of the generated HS256 signing key. HS256 needs >= 32 bytes (256 bits)."
  type        = number
  default     = 64

  validation {
    condition     = var.jwt_secret_length >= 32
    error_message = "HS256 keys must be at least 32 characters (256 bits)."
  }
}

variable "parameters" {
  description = <<-EOT
    Plain (non-secret) configuration published to SSM Parameter Store under
    /<name>/<key>. Example: { "kafka/bootstrap-servers" = "b-1...:9092" }.
  EOT
  type        = map(string)
  default     = {}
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

variable "placeholder_secrets" {
  description = "Secret names (under <name>/) created with a blank placeholder; the real value is set outside Terraform, e.g. [\"anthropic-api-key\"]."
  type        = set(string)
  default     = []
}
