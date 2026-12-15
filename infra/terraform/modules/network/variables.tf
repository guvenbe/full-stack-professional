variable "name" {
  description = "Prefix for every resource name, e.g. \"fsp-localstack\"."
  type        = string
}

variable "vpc_cidr" {
  description = "CIDR block of the VPC. Subnets are carved out of it with cidrsubnet()."
  type        = string
  default     = "10.20.0.0/16"

  validation {
    condition     = can(cidrhost(var.vpc_cidr, 0))
    error_message = "vpc_cidr must be a valid IPv4 CIDR block, e.g. 10.20.0.0/16."
  }
}

variable "az_count" {
  description = "How many availability zones to spread subnets over. RDS needs at least 2."
  type        = number
  default     = 2

  validation {
    condition     = var.az_count >= 2 && var.az_count <= 4
    error_message = "az_count must be between 2 and 4 (an RDS subnet group needs >= 2 AZs)."
  }
}

variable "app_ports" {
  description = "Container ports of the Spring Boot services that the load balancer may reach."
  type        = list(number)
  default     = [8080, 8081]
}

variable "internal_app_ports" {
  description = "Ports app tasks may open to EACH OTHER (not reachable from the ALB), e.g. gRPC 50051."
  type        = list(number)
  default     = []
}

variable "enable_nat_gateway" {
  description = <<-EOT
    Create a NAT gateway so tasks in private subnets can reach the internet
    (e.g. to pull images from Docker Hub). Costs money on real AWS (~$32/month + data),
    so it is off by default; LocalStack does not need it.
  EOT
  type        = bool
  default     = false
}

variable "tags" {
  description = "Extra tags added to every resource."
  type        = map(string)
  default     = {}
}
