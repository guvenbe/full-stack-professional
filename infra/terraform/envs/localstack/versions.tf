terraform {
  # terraform test with mock providers + override_during needs >= 1.11
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.75" # pessimistic constraint: any 6.x >= 6.75, never 7.0
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.9"
    }
    postgresql = {
      source  = "cyrilgdn/postgresql"
      version = "~> 1.27"
    }
  }

  # State: local file (terraform.tfstate) - fine for a throw-away LocalStack lab.
  # Real teams use a remote backend, see envs/aws/versions.tf.
}
