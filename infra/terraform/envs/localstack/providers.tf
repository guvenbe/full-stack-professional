# -----------------------------------------------------------------------------
# AWS provider pointed at LocalStack
#
# Every AWS service is served by LocalStack on ONE port (4566, the "edge").
# We tell the provider:
#   * fake credentials are fine          (skip_credentials_validation)
#   * don't call STS/IAM to find the account id (skip_requesting_account_id)
#   * don't validate the region name     (skip_region_validation)
#   * talk path-style to S3              (http://localhost:4566/<bucket>)
#   * and send each service to LocalStack (endpoints block)
# -----------------------------------------------------------------------------

provider "aws" {
  region     = var.region
  access_key = "test"
  secret_key = "test"

  skip_credentials_validation = true
  skip_metadata_api_check     = true
  skip_requesting_account_id  = true
  skip_region_validation      = true
  s3_use_path_style           = true

  endpoints {
    ec2              = var.localstack_endpoint
    ecr              = var.localstack_endpoint
    ecs              = var.localstack_endpoint
    elbv2            = var.localstack_endpoint
    iam              = var.localstack_endpoint
    kafka            = var.localstack_endpoint
    logs             = var.localstack_endpoint
    rds              = var.localstack_endpoint
    s3               = var.localstack_endpoint
    secretsmanager   = var.localstack_endpoint
    servicediscovery = var.localstack_endpoint # Cloud Map (only used with enable_realtime)
    ssm              = var.localstack_endpoint
    sts              = var.localstack_endpoint
    kms              = var.localstack_endpoint
    cloudfront       = var.localstack_endpoint
  }

  # default_tags are added to every taggable resource from this provider
  default_tags {
    tags = {
      Project     = "full-stack-professional"
      Environment = "localstack"
      ManagedBy   = "terraform"
    }
  }
}

# -----------------------------------------------------------------------------
# PostgreSQL provider - connects to the RDS instance created above, as the
# master user, to create roles and the second database.
#
# Its configuration depends on resources (endpoint, secret) that only exist
# after RDS is created. That works because this provider connects lazily (on
# first use). On real AWS the DB is private, so Terraform must run from inside
# the VPC (CI runner, bastion/SSM tunnel) for this provider to reach it.
# -----------------------------------------------------------------------------

# Data source: read the RDS-managed master secret to get the password.
data "aws_secretsmanager_secret_version" "rds_master" {
  secret_id = module.stack.rds_master_secret_arn
}

provider "postgresql" {
  host      = module.stack.rds_address
  port      = module.stack.rds_port
  database  = "postgres"
  username  = module.stack.rds_master_username
  password  = jsondecode(data.aws_secretsmanager_secret_version.rds_master.secret_string)["password"]
  sslmode   = "disable" # LocalStack's Postgres has no TLS; use "require" on real AWS
  superuser = false     # the RDS master user is NOT a real superuser (rds_superuser)

  connect_timeout = 30
}
