# Real AWS: no endpoints, no fake keys. Credentials come from the usual chain
# (AWS_PROFILE / SSO / env vars / CI OIDC role) - never put keys in code.
provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Project     = "full-stack-professional"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}

data "aws_secretsmanager_secret_version" "rds_master" {
  secret_id = module.stack.rds_master_secret_arn
}

# The DB is private (publicly_accessible = false). Run Terraform from inside
# the VPC (CI runner in the VPC) or open a tunnel first, e.g. SSM port forward:
#   aws ssm start-session --target <bastion-id> \
#     --document-name AWS-StartPortForwardingSessionToRemoteHost \
#     --parameters host=<rds-address>,portNumber=5432,localPortNumber=5432
# and set var.postgres_host_override = "localhost".
provider "postgresql" {
  host      = var.postgres_host_override != "" ? var.postgres_host_override : module.stack.rds_address
  port      = module.stack.rds_port
  database  = "postgres"
  username  = module.stack.rds_master_username
  password  = jsondecode(data.aws_secretsmanager_secret_version.rds_master.secret_string)["password"]
  sslmode   = "require"
  superuser = false
}
