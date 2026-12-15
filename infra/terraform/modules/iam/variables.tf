variable "name" {
  description = "Prefix for role names."
  type        = string
}

variable "bucket_arn" {
  description = "ARN of the customer profile image bucket."
  type        = string
}

variable "bucket_prefix" {
  description = "Key prefix the backend writes to (see CustomerService: profile-images/{id}/{imageId})."
  type        = string
  default     = "profile-images/"
}

variable "jwt_secret_arn" {
  description = "ARN of the JWT secret (both services read it)."
  type        = string
}

variable "db_secret_arns" {
  description = "service name => ARN of that service's DB secret. Must contain 'api' and 'notification'."
  type        = map(string)
}

variable "ssm_parameter_arns" {
  description = "ARNs of SSM parameters both services may read."
  type        = list(string)
  default     = []
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}

variable "extra_services" {
  description = "Additional services that get a task role reading exactly secret_arns (+ SSM config). Key = service name."
  type = map(object({
    secret_arns = list(string)
  }))
  default = {}
}
