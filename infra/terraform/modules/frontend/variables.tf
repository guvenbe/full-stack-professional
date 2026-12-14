variable "bucket_name" {
  description = "Bucket that serves the React build as a static website."
  type        = string
}

variable "force_destroy" {
  description = "Allow destroy of a non-empty bucket."
  type        = bool
  default     = true
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}
