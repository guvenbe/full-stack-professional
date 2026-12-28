# Unit tests for the RDS module: security properties we never want to regress.
#   cd infra/terraform/modules/rds && terraform init && terraform test -filter=tests/unit.tftest.hcl

mock_provider "aws" {}

variables {
  name               = "unit"
  engine_version     = "18"
  subnet_ids         = ["subnet-a", "subnet-b"]
  security_group_ids = ["sg-db"]
}

run "database_is_private_and_encrypted" {
  command = plan

  assert {
    condition     = aws_db_instance.this.publicly_accessible == false
    error_message = "The database must not be publicly accessible."
  }

  assert {
    condition     = aws_db_instance.this.storage_encrypted == true
    error_message = "Storage must be encrypted at rest."
  }

  assert {
    condition     = aws_db_instance.this.manage_master_user_password == true
    error_message = "The master password must be managed by RDS in Secrets Manager."
  }

  assert {
    condition     = aws_db_instance.this.password == null
    error_message = "No plain-text master password may be set in Terraform."
  }

  assert {
    condition = (
      length(aws_db_instance.this.vpc_security_group_ids) == 1 &&
      contains(aws_db_instance.this.vpc_security_group_ids, "sg-db")
    )
    error_message = "Only the DB security group may be attached."
  }
}

run "parameter_group_matches_major_version" {
  command = plan

  assert {
    condition     = aws_db_parameter_group.this.family == "postgres18"
    error_message = "Parameter group family must follow engine_version."
  }
}

run "backups_are_on" {
  command = plan

  assert {
    condition     = aws_db_instance.this.backup_retention_period >= 1
    error_message = "Automated backups must be enabled."
  }
}

run "needs_two_subnets" {
  command = plan

  variables {
    subnet_ids = ["subnet-a"]
  }

  expect_failures = [var.subnet_ids]
}
