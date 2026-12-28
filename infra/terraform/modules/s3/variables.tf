variable "bucket_name" {
  description = "Globally unique bucket name for customer profile images."
  type        = string

  validation {
    condition     = can(regex("^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$", var.bucket_name))
    error_message = "Bucket names: 3-63 chars, lowercase letters, digits, dots and hyphens."
  }
}

variable "force_destroy" {
  description = "Allow `terraform destroy` to delete a non-empty bucket. true for labs, false for prod!"
  type        = bool
  default     = false
}

variable "noncurrent_version_expiration_days" {
  description = "Delete old (overwritten/deleted) object versions after N days."
  type        = number
  default     = 30
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}
