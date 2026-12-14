terraform {
  required_version = ">= 1.11"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.75"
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

  # Remote state for a real team: an S3 bucket (versioned, encrypted, private).
  # use_lockfile = native S3 state locking (Terraform >= 1.10, no DynamoDB table needed).
  # Create the bucket once by hand (or with a tiny bootstrap config), then uncomment.
  #
  # backend "s3" {
  #   bucket       = "my-company-terraform-state"
  #   key          = "full-stack-professional/prod/terraform.tfstate"
  #   region       = "eu-west-1"
  #   encrypt      = true
  #   use_lockfile = true
  # }
}
