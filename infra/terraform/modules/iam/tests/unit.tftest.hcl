# Unit test for the IAM module - with the REAL aws provider, but plan only.
# aws_iam_policy_document is computed locally by the provider (no API call),
# so we can assert on the actual rendered JSON without any AWS account.

provider "aws" {
  region                      = "eu-west-1"
  access_key                  = "test"
  secret_key                  = "test"
  skip_credentials_validation = true
  skip_requesting_account_id  = true
  skip_metadata_api_check     = true
}

variables {
  name           = "unit"
  bucket_arn     = "arn:aws:s3:::unit-bucket"
  jwt_secret_arn = "arn:aws:secretsmanager:eu-west-1:000000000000:secret:jwt"
  db_secret_arns = {
    api          = "arn:aws:secretsmanager:eu-west-1:000000000000:secret:db-api"
    notification = "arn:aws:secretsmanager:eu-west-1:000000000000:secret:db-notification"
  }
}

run "api_policy_is_least_privilege" {
  command = plan

  assert {
    condition = alltrue(flatten([
      for s in jsondecode(output.api_policy_json).Statement : [
        for a in flatten([s.Action]) : !strcontains(a, "*")
      ]
    ]))
    error_message = "No wildcard actions allowed."
  }

  assert {
    condition = contains(
      flatten([for s in jsondecode(output.api_policy_json).Statement : flatten([s.Resource])]),
      "arn:aws:s3:::unit-bucket/profile-images/*"
    )
    error_message = "S3 access must be limited to the profile-images/ prefix."
  }

  assert {
    condition = !contains(
      flatten([for s in jsondecode(output.api_policy_json).Statement : flatten([s.Resource])]),
      "arn:aws:secretsmanager:eu-west-1:000000000000:secret:db-notification"
    )
    error_message = "The api must not be able to read the notification-service DB secret."
  }
}

run "no_extra_roles_by_default" {
  command = plan

  assert {
    condition     = length(aws_iam_role.extra) == 0 && toset(keys(output.task_role_arns)) == toset(["api", "notification"])
    error_message = "Only the api and notification roles exist unless extra_services is set."
  }
}

run "extra_service_reads_only_its_secrets" {
  command = plan

  variables {
    extra_services = {
      assistant = {
        secret_arns = [
          "arn:aws:secretsmanager:eu-west-1:000000000000:secret:db-assistant",
          "arn:aws:secretsmanager:eu-west-1:000000000000:secret:jwt",
          "arn:aws:secretsmanager:eu-west-1:000000000000:secret:anthropic-api-key",
        ]
      }
    }
  }

  assert {
    condition     = aws_iam_role.extra["assistant"].name == "unit-assistant-task"
    error_message = "The assistant role must be named <name>-assistant-task."
  }

  assert {
    condition = toset(flatten([
      for s in jsondecode(output.extra_policy_json["assistant"]).Statement : flatten([s.Resource])
      ])) == toset([
      "arn:aws:secretsmanager:eu-west-1:000000000000:secret:db-assistant",
      "arn:aws:secretsmanager:eu-west-1:000000000000:secret:jwt",
      "arn:aws:secretsmanager:eu-west-1:000000000000:secret:anthropic-api-key",
    ])
    error_message = "The assistant may read exactly its DB secret, the JWT secret and the Anthropic key."
  }
}
