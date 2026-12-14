# Integration test: really creates network + RDS in LocalStack, checks the
# result, then destroys everything again (terraform test always cleans up).
#   LocalStack must be running:  infra/scripts/up.sh   (SKIP_APPLY=1 is enough)
#   cd infra/terraform/modules/rds && terraform test -filter=tests/integration.tftest.hcl

provider "aws" {
  region                      = "eu-west-1"
  access_key                  = "test"
  secret_key                  = "test"
  skip_credentials_validation = true
  skip_requesting_account_id  = true
  skip_metadata_api_check     = true
  endpoints {
    ec2            = "http://localhost:4566"
    rds            = "http://localhost:4566"
    secretsmanager = "http://localhost:4566"
    sts            = "http://localhost:4566"
    kms            = "http://localhost:4566"
  }
}

# run 1: create a network with the sibling module (a "setup" step)
run "network" {
  command = apply

  module {
    source = "../network"
  }

  variables {
    name     = "tftest"
    vpc_cidr = "10.99.0.0/16"
  }
}

# run 2: the module under test, wired to run 1's outputs
run "rds_comes_up" {
  command = apply

  variables {
    name                = "tftest"
    engine_version      = "18"
    subnet_ids          = run.network.private_subnet_ids
    security_group_ids  = [run.network.db_security_group_id]
    require_ssl         = false
    skip_final_snapshot = true
  }

  assert {
    condition     = startswith(output.engine_version_actual, "18")
    error_message = "Expected PostgreSQL 18, got ${output.engine_version_actual}."
  }

  assert {
    condition     = can(regex("^arn:aws:secretsmanager:", output.master_user_secret_arn))
    error_message = "RDS should have created a Secrets Manager secret for the master password."
  }

  assert {
    condition     = output.port > 0
    error_message = "The instance must report a port."
  }
}
