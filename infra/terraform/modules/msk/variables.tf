variable "name" {
  description = "Cluster name prefix."
  type        = string
}

variable "kafka_version" {
  description = "Apache Kafka version offered by MSK (KRaft-based 3.7.x+ on real AWS)."
  type        = string
  default     = "3.8.x"
}

variable "broker_instance_type" {
  description = "Broker size. kafka.t3.small is the cheapest provisioned option."
  type        = string
  default     = "kafka.t3.small"
}

variable "subnet_ids" {
  description = "Client subnets; one broker per subnet (number_of_broker_nodes must be a multiple)."
  type        = list(string)
}

variable "security_group_ids" {
  description = "Security groups of the brokers (kafka SG from the network module)."
  type        = list(string)
}

variable "ebs_volume_size" {
  description = "Storage per broker in GiB."
  type        = number
  default     = 20
}

variable "tags" {
  description = "Extra tags."
  type        = map(string)
  default     = {}
}
