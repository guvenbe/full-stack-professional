# Unit tests for the network module.
#   cd infra/terraform/modules/network && terraform init && terraform test
#
# mock_provider: no AWS (or LocalStack) needed. Resources get fake computed
# values, data sources return what we tell them. Runs in a second, offline.

mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = {
      names = ["eu-west-1a", "eu-west-1b", "eu-west-1c"]
    }
  }
}

variables {
  name = "unit"
}

# Give the security groups predictable IDs so we can assert on references.
override_resource {
  target          = aws_security_group.app
  override_during = plan # default is apply: in a plan the id would be "unknown"
  values          = { id = "sg-app" }
}

override_resource {
  target          = aws_security_group.alb
  override_during = plan
  values          = { id = "sg-alb" }
}

run "subnets_are_spread_over_two_azs" {
  command = plan

  assert {
    condition     = length(aws_subnet.private) == 2 && length(aws_subnet.public) == 2
    error_message = "Expected 2 public and 2 private subnets."
  }

  assert {
    condition     = aws_subnet.private[0].availability_zone != aws_subnet.private[1].availability_zone
    error_message = "Private subnets must be in different AZs (RDS needs that)."
  }

  assert {
    condition     = alltrue([for s in aws_subnet.private : s.map_public_ip_on_launch != true]) # unset (null) is fine too
    error_message = "Private subnets must not hand out public IPs."
  }
}

run "database_only_reachable_from_app_tier" {
  command = plan

  assert {
    condition     = aws_vpc_security_group_ingress_rule.db_from_app.referenced_security_group_id == "sg-app"
    error_message = "DB ingress must reference the app security group."
  }

  assert {
    condition     = aws_vpc_security_group_ingress_rule.db_from_app.cidr_ipv4 == null
    error_message = "DB ingress must not be opened to a CIDR range."
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.db_from_app.from_port == 5432 &&
      aws_vpc_security_group_ingress_rule.db_from_app.to_port == 5432
    )
    error_message = "DB ingress must be exactly port 5432."
  }
}

run "apps_only_reachable_from_alb" {
  command = plan

  assert {
    condition     = alltrue([for r in aws_vpc_security_group_ingress_rule.app_from_alb : r.referenced_security_group_id == "sg-alb"])
    error_message = "App ingress must only come from the ALB security group."
  }
}

run "no_nat_gateway_by_default" {
  command = plan

  assert {
    condition     = length(aws_nat_gateway.this) == 0
    error_message = "NAT gateway costs money and must be opt-in."
  }
}

run "rejects_single_az" {
  command = plan

  variables {
    az_count = 1
  }

  # a test that EXPECTS the variable validation to fail
  expect_failures = [var.az_count]
}
