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
