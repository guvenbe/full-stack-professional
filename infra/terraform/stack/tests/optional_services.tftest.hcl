# Unit tests for the opt-in services of the stack (enable_assistant, enable_realtime).
#   cd infra/terraform/stack && terraform init && terraform test
#
# All three providers are mocked: no LocalStack, no AWS, no Postgres. Plan only.
# Assertions read module outputs; values that are only known after apply
# (ARNs, the RDS host) are avoided on purpose: an assertion on an unknown
# value cannot be evaluated in a plan. Lists from outputs are compared with
# tolist([...]): a bare [...] literal is a tuple, and list != tuple.

mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = { names = ["eu-west-1a", "eu-west-1b"] }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
}
mock_provider "postgresql" {}
mock_provider "random" {}

# Predictable security group IDs, so we can check WHO may reach a port.
override_resource {
  target          = module.network.aws_security_group.alb
  override_during = plan
  values          = { id = "sg-alb" }
}

override_resource {
  target          = module.network.aws_security_group.app
  override_during = plan
  values          = { id = "sg-app" }
}

# Same knobs as envs/localstack.
variables {
  name                    = "unit"
  region                  = "eu-west-1"
  lab_mode                = true
  rds_engine_version      = "18"
  rds_require_ssl         = false
  db_locale               = "C.UTF-8"
  customer_bucket_name    = "unit-customer-images"
  enable_msk              = false
  kafka_bootstrap_servers = "localhost:19092"
  ecs_assign_public_ip    = true
}

run "flags_off_add_nothing" {
  command = plan

  assert {
    condition     = toset(keys(output.db_roles)) == toset(["api", "notification"])
    error_message = "Default stack must only have the api and notification databases/roles."
  }

  assert {
    condition     = length(output.db_extensions) == 0
    error_message = "No Postgres extensions by default."
  }

  assert {
    condition     = output.anthropic_api_key_secret_name == null
    error_message = "No Anthropic key secret by default."
  }

  assert {
    condition     = toset(keys(output.ecr_repository_urls)) == toset(["api", "notification"])
    error_message = "Default stack must only have the api and notification ECR repos/services."
  }

  assert {
    condition     = toset(keys(output.task_role_arns)) == toset(["api", "notification"])
    error_message = "Default stack must only have the two task roles."
  }

  assert {
    condition     = output.service_discovery_namespace == null
    error_message = "No Cloud Map namespace by default."
  }

  assert {
    condition     = module.network.app_ingress_sources == { "8080" = "sg-alb", "8081" = "sg-alb" }
    error_message = "Default app ingress must be exactly 8080/8081 from the ALB."
  }

  assert {
    condition     = length(output.ssm_parameters) == 6
    error_message = "Default stack has 6 SSM parameters."
  }

  assert {
    condition     = module.ecs[0].alb_target_ports == { api = 8080, notification = 8081 }
    error_message = "Default ALB target groups must be api:8080 and notification:8081."
  }
}

run "assistant_enabled" {
  command = plan

  variables {
    enable_assistant = true
  }

  assert {
    condition     = output.db_roles["assistant"] == "assistant_svc"
    error_message = "assistant must get its own role assistant_svc."
  }

  assert {
    condition     = module.db_bootstrap.databases["assistant"] == "assistant"
    error_message = "assistant must own the database 'assistant'."
  }

  assert {
    condition     = output.db_extensions == { "assistant/vector" = "assistant" }
    error_message = "pgvector must be created in the assistant database (and nowhere else)."
  }

  assert {
    condition     = contains(keys(output.db_secret_arns), "assistant")
    error_message = "assistant must get its own DB credentials secret."
  }

  assert {
    condition     = output.anthropic_api_key_secret_name == "unit/anthropic-api-key"
    error_message = "A placeholder secret for ANTHROPIC_API_KEY must be created."
  }

  assert {
    condition     = contains(keys(output.task_role_arns), "assistant")
    error_message = "assistant must get its own task role."
  }

  assert {
    condition     = toset(keys(output.ecr_repository_urls)) == toset(["api", "notification", "assistant"])
    error_message = "Exactly one extra ECR repo/ECS service (assistant)."
  }

  assert {
    condition     = module.ecs[0].alb_target_ports["assistant"] == 8082 && module.ecs[0].alb_path_patterns["assistant"] == tolist(["/api/v1/assistant*"])
    error_message = "assistant must be routed /api/v1/assistant* -> 8082."
  }

  assert {
    condition     = module.network.app_ingress_sources["8082"] == "sg-alb"
    error_message = "The ALB must be allowed to reach 8082."
  }

  assert {
    condition     = contains(keys(output.ssm_parameters), "db/assistant/jdbc-url")
    error_message = "The assistant JDBC URL must be published to SSM."
  }

  assert {
    condition     = output.service_discovery_namespace == null
    error_message = "assistant alone needs no Cloud Map."
  }
}

run "assistant_without_pgvector_extension" {
  command = plan

  variables {
    enable_assistant          = true
    enable_pgvector_extension = false
  }

  assert {
    condition     = length(output.db_extensions) == 0 && output.db_roles["assistant"] == "assistant_svc"
    error_message = "enable_pgvector_extension = false must skip only the extension."
  }
}

run "realtime_enabled" {
  command = plan

  variables {
    enable_realtime = true
  }

  assert {
    condition     = toset(keys(output.ecr_repository_urls)) == toset(["api", "notification", "event-gateway", "event-analytics"])
    error_message = "enable_realtime must add exactly event-gateway and event-analytics."
  }

  assert {
    condition     = module.ecs[0].alb_target_ports["event-gateway"] == 8083 && module.ecs[0].alb_target_ports["event-analytics"] == 8084
    error_message = "ALB must forward to gateway:8083 and analytics:8084."
  }

  assert {
    condition     = module.ecs[0].alb_path_patterns["event-gateway"] == tolist(["/ws/events*", "/sse/events*"])
    error_message = "Gateway must be routed /ws/events* and /sse/events*."
  }

  assert {
    condition     = contains(module.ecs[0].container_ports["event-analytics"], 50051)
    error_message = "The analytics container must listen on gRPC 50051."
  }

  # the heart of it: gRPC is NOT public
  assert {
    condition     = !contains(values(module.ecs[0].alb_target_ports), 50051)
    error_message = "gRPC 50051 must not have an ALB target group."
  }

  assert {
    condition     = module.network.app_ingress_sources["50051"] == "sg-app"
    error_message = "Only app tasks (app SG self-reference) may reach 50051, not the ALB."
  }

  assert {
    condition     = module.network.app_ingress_sources["8083"] == "sg-alb" && module.network.app_ingress_sources["8084"] == "sg-alb"
    error_message = "The ALB must be allowed to reach 8083 and 8084."
  }

  assert {
    condition     = output.service_discovery_namespace == "unit.internal"
    error_message = "Analytics must be discoverable in Cloud Map (unit.internal)."
  }

  assert {
    condition     = toset(keys(output.db_roles)) == toset(["api", "notification"])
    error_message = "The Rust services need no database."
  }

  assert {
    condition     = toset(keys(output.task_role_arns)) == toset(["api", "notification"])
    error_message = "The Rust services make no AWS calls: no task roles."
  }
}

run "both_enabled" {
  command = plan

  variables {
    enable_assistant = true
    enable_realtime  = true
  }

  assert {
    condition     = length(output.ecr_repository_urls) == 5
    error_message = "Both flags: 5 services."
  }

  assert {
    condition     = length(distinct(values(module.ecs[0].alb_target_ports))) == 5
    error_message = "Every service needs its own port/target group."
  }
}
