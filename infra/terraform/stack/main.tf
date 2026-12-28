# -----------------------------------------------------------------------------
# Stack = the whole system, wired from small modules.
#
# Each env (envs/localstack, envs/aws) is a thin ROOT module that only
# configures providers + variables and calls this module. That way LocalStack
# and real AWS run exactly the same infrastructure code.
#
#            network ──────────────┬──────────────┬──────────────┐
#               │                  │              │              │
#              rds ── db-bootstrap │             msk            ecs ── iam
#               │         │        │              │              │
#               └──── secrets (JWT + SSM config) ─┘             s3
#
# Optional services (off by default, so the default plan is unchanged):
#   enable_assistant -> assistant-service (8082): database "assistant" with
#                       pgvector, task role, placeholder ANTHROPIC_API_KEY
#                       secret, ECS service behind /api/v1/assistant*
#   enable_realtime  -> event-gateway (8083, WebSocket/SSE via the ALB) and
#                       event-analytics (8084 via the ALB, gRPC 50051 internal
#                       only, found through Cloud Map)
# -----------------------------------------------------------------------------

locals {
  recovery_window = var.lab_mode ? 0 : 7

  kafka_bootstrap = var.enable_msk ? module.msk[0].bootstrap_brokers : var.kafka_bootstrap_servers

  # the two Spring Boot services and the databases/roles they own
  core_db_services = {
    api          = { database = "customer", role = "customer_svc" }
    notification = { database = "notification", role = "notification_svc" }
  }

  # Optional entries use a filtering for expression `{ for ... : k => v if flag }`
  # (an empty map when the flag is off). `flag ? {...} : {}` works too; the
  # for form just reads the same for every optional piece below.
  assistant_db_services = {
    for k, v in {
      assistant = {
        database   = "assistant"
        role       = "assistant_svc"
        extensions = var.enable_pgvector_extension ? ["vector"] : []
      }
    } : k => v if var.enable_assistant
  }

  db_services = merge(local.core_db_services, local.assistant_db_services)

  # Ports the ALB may reach on the app tier (network module default = [8080, 8081]).
  app_ports = concat(
    [8080, 8081],
    var.enable_assistant ? [8082] : [],
    var.enable_realtime ? [8083, 8084] : [],
  )

  # The assistant's /ask/stream SSE can be silent while Claude thinks
  # (SseEmitter timeout: 3 min); the Rust services send keep-alives every 10-15 s,
  # so they are fine with the AWS default of 60 s. null = leave the default
  # (and the default plan) untouched.
  alb_idle_timeout = var.enable_assistant ? 180 : null

  analytics_grpc_port = 50051
}

# ---- 1. Network -------------------------------------------------------------
module "network" {
  source = "../modules/network"

  name               = var.name
  vpc_cidr           = var.vpc_cidr
  app_ports          = local.app_ports
  internal_app_ports = var.enable_realtime ? [local.analytics_grpc_port] : []
  tags               = var.tags
}

# ---- 2. RDS PostgreSQL ------------------------------------------------------
module "rds" {
  source = "../modules/rds"

  name                = var.name
  engine_version      = var.rds_engine_version
  instance_class      = var.rds_instance_class
  multi_az            = var.rds_multi_az
  require_ssl         = var.rds_require_ssl
  db_name             = "customer"
  subnet_ids          = module.network.private_subnet_ids
  security_group_ids  = [module.network.db_security_group_id]
  deletion_protection = !var.lab_mode
  skip_final_snapshot = var.lab_mode
  tags                = var.tags
}

# Roles + second database + per-service secrets (uses the postgresql provider
# configured by the root module).
module "db_bootstrap" {
  source = "../modules/db-bootstrap"

  name                        = var.name
  db_host                     = module.rds.address
  db_port                     = module.rds.port
  initial_database            = module.rds.db_name
  services                    = local.db_services
  admin_role                  = module.rds.master_username
  extension_drop_cascade      = var.lab_mode
  db_locale                   = var.db_locale
  secret_recovery_window_days = local.recovery_window
  tags                        = var.tags
}

# ---- 3. S3 ------------------------------------------------------------------
module "s3" {
  source = "../modules/s3"

  bucket_name   = var.customer_bucket_name
  force_destroy = var.lab_mode
  tags          = var.tags
}

# ---- 4. Secrets + SSM config ------------------------------------------------
module "secrets" {
  source = "../modules/secrets"

  name                        = var.name
  secret_recovery_window_days = local.recovery_window
  tags                        = var.tags

  # created empty; set the real key with `aws secretsmanager put-secret-value`
  placeholder_secrets = var.enable_assistant ? ["anthropic-api-key"] : []

  parameters = merge(
    {
      "db/host"                  = module.rds.address
      "db/port"                  = tostring(module.rds.port)
      "db/customer/jdbc-url"     = module.db_bootstrap.jdbc_urls["api"]
      "db/notification/jdbc-url" = module.db_bootstrap.jdbc_urls["notification"]
      "kafka/bootstrap-servers"  = local.kafka_bootstrap
      "s3/customer-bucket"       = module.s3.bucket_name
    },
    { for k, v in { "db/assistant/jdbc-url" = try(module.db_bootstrap.jdbc_urls["assistant"], "") } : k => v if var.enable_assistant },
  )
}

module "iam" {
  source = "../modules/iam"

  name               = var.name
  bucket_arn         = module.s3.bucket_arn
  jwt_secret_arn     = module.secrets.jwt_secret_arn
  db_secret_arns     = module.db_bootstrap.secret_arns
  ssm_parameter_arns = values(module.secrets.parameter_arns)
  tags               = var.tags

  # assistant-service: its DB secret, the JWT secret, the Anthropic key secret
  extra_services = {
    for k, v in {
      assistant = {
        secret_arns = [
          try(module.db_bootstrap.secret_arns["assistant"], ""),
          module.secrets.jwt_secret_arn,
          try(module.secrets.placeholder_secret_arns["anthropic-api-key"], ""),
        ]
      }
    } : k => v if var.enable_assistant
  }
}

# ---- 5. Kafka (MSK) ---------------------------------------------------------
# count = 0/1 is the classic way to make a whole module optional.
module "msk" {
  source = "../modules/msk"
  count  = var.enable_msk ? 1 : 0

  name               = var.name
  subnet_ids         = module.network.private_subnet_ids
  security_group_ids = [module.network.kafka_security_group_id]
  tags               = var.tags
}

# ---- 6. Compute (ECR + ECS Fargate + ALB) -----------------------------------
module "ecs" {
  source = "../modules/ecs"
  count  = var.enable_ecs ? 1 : 0

  name                      = var.name
  region                    = var.region
  vpc_id                    = module.network.vpc_id
  public_subnet_ids         = module.network.public_subnet_ids
  task_subnet_ids           = var.ecs_assign_public_ip ? module.network.public_subnet_ids : module.network.private_subnet_ids
  assign_public_ip          = var.ecs_assign_public_ip
  alb_security_group_id     = module.network.alb_security_group_id
  app_security_group_id     = module.network.app_security_group_id
  force_delete_repositories = var.lab_mode
  alb_idle_timeout          = local.alb_idle_timeout
  tags                      = var.tags

  services = merge(local.core_ecs_services, local.assistant_ecs_services, local.realtime_ecs_services)
}

locals {
  core_ecs_services = {
    api = {
      repository    = "amigoscode/amigoscode-api"
      image_tag     = var.image_tag
      port          = 8080
      priority      = 10
      desired_count = var.ecs_desired_count
      path_patterns = ["/api/v1/customers*", "/api/v1/auth*"]
      task_role_arn = module.iam.task_role_arns["api"]
      environment = {
        SPRING_DATASOURCE_URL      = module.db_bootstrap.jdbc_urls["api"]
        SPRING_DATASOURCE_USERNAME = module.db_bootstrap.roles["api"]
        KAFKA_BOOTSTRAP_SERVERS    = local.kafka_bootstrap
        AWS_REGION                 = var.region
        AWS_S3_MOCK                = "false"
        AWS_S3_BUCKETS_CUSTOMER    = module.s3.bucket_name
      }
      secrets = {
        # "<secret arn>:<json key>::" pulls one key out of a JSON secret
        SPRING_DATASOURCE_PASSWORD = "${module.db_bootstrap.secret_arns["api"]}:password::"
        JWT_SECRET                 = module.secrets.jwt_secret_arn
      }
    }
    notification = {
      repository    = "amigoscode/notification-service"
      image_tag     = var.image_tag
      port          = 8081
      priority      = 20
      desired_count = var.ecs_desired_count
      path_patterns = ["/api/v1/notifications*"]
      task_role_arn = module.iam.task_role_arns["notification"]
      environment = {
        SPRING_DATASOURCE_URL      = module.db_bootstrap.jdbc_urls["notification"]
        SPRING_DATASOURCE_USERNAME = module.db_bootstrap.roles["notification"]
        KAFKA_BOOTSTRAP_SERVERS    = local.kafka_bootstrap
      }
      secrets = {
        SPRING_DATASOURCE_PASSWORD = "${module.db_bootstrap.secret_arns["notification"]}:password::"
        JWT_SECRET                 = module.secrets.jwt_secret_arn
      }
    }
  }

  # ---- optional: assistant-service (Spring Boot + pgvector + Claude) --------
  assistant_ecs_services = {
    for k, v in {
      assistant = {
        repository    = "amigoscode/assistant-service"
        image_tag     = var.image_tag
        port          = 8082
        priority      = 30
        desired_count = var.ecs_desired_count
        path_patterns = ["/api/v1/assistant*"]
        task_role_arn = try(module.iam.task_role_arns["assistant"], null)
        # ONNX embedding model + DJL native libs live in memory: give it room
        cpu    = 1024
        memory = 2048
        # first start downloads the model (~300 MB) and embeds the corpus
        health_check_grace_period_seconds = 300
        environment = {
          SPRING_DATASOURCE_URL      = try(module.db_bootstrap.jdbc_urls["assistant"], "")
          SPRING_DATASOURCE_USERNAME = try(module.db_bootstrap.roles["assistant"], "")
          KAFKA_BOOTSTRAP_SERVERS    = local.kafka_bootstrap
          # Fargate task storage is ephemeral: the model is re-downloaded on every
          # task start (needs internet egress: NAT or public IP)
          ASSISTANT_MODEL_CACHE = "/tmp/models/onnx"
          DJL_CACHE_DIR         = "/tmp/models/djl"
          # the image has no corpus; a missing directory is logged, not fatal
          ASSISTANT_CORPUS_PATH = var.assistant_corpus_path
        }
        secrets = {
          SPRING_DATASOURCE_PASSWORD = "${try(module.db_bootstrap.secret_arns["assistant"], "")}:password::"
          JWT_SECRET                 = module.secrets.jwt_secret_arn
          # blank placeholder until someone runs put-secret-value -> retrieval-only answers
          ANTHROPIC_API_KEY = try(module.secrets.placeholder_secret_arns["anthropic-api-key"], "")
        }
      }
    } : k => v if var.enable_assistant
  }

  # ---- optional: Rust real-time pipeline ------------------------------------
  # Cloud Map name of the analytics tasks (namespace created by the ecs module)
  analytics_grpc_url = "http://event-analytics.${var.name}.internal:${local.analytics_grpc_port}"

  realtime_ecs_services = {
    for k, v in {
      "event-gateway" = {
        repository    = "amigoscode/event-gateway"
        image_tag     = var.image_tag
        port          = 8083
        priority      = 40
        desired_count = var.ecs_desired_count
        path_patterns = ["/ws/events*", "/sse/events*"]
        health_path   = "/health"
        task_role_arn = null # makes no AWS API calls itself
        cpu           = 256
        memory        = 512
        # a native binary is up in about a second
        health_check_grace_period_seconds = 30
        environment = {
          HTTP_ADDR               = "0.0.0.0:8083"
          KAFKA_BOOTSTRAP_SERVERS = local.kafka_bootstrap
          ANALYTICS_GRPC_URL      = local.analytics_grpc_url
          RUST_LOG                = "info,rdkafka=warn"
          LOG_FORMAT              = "json"
        }
        secrets = {
          JWT_SECRET = module.secrets.jwt_secret_arn
        }
      }
      "event-analytics" = {
        repository     = "amigoscode/event-analytics"
        image_tag      = var.image_tag
        port           = 8084 # HTTP: /api/stats, /api/stats/stream via the ALB
        internal_ports = [local.analytics_grpc_port]
        discoverable   = true # -> event-analytics.<name>.internal
        priority       = 50
        desired_count  = var.ecs_desired_count
        path_patterns  = ["/api/stats*"]
        health_path    = "/health"
        task_role_arn  = null
        cpu            = 256
        memory         = 512

        health_check_grace_period_seconds = 30
        environment = {
          HTTP_ADDR            = "0.0.0.0:8084"
          GRPC_ADDR            = "0.0.0.0:${local.analytics_grpc_port}"
          CORS_ALLOWED_ORIGINS = var.realtime_cors_allowed_origins
          RUST_LOG             = "info"
          LOG_FORMAT           = "json"
        }
      }
    } : k => v if var.enable_realtime
  }
}

# ---- 7. Frontend ------------------------------------------------------------
module "frontend" {
  source = "../modules/frontend"
  count  = var.enable_frontend ? 1 : 0

  bucket_name   = var.frontend_bucket_name != "" ? var.frontend_bucket_name : "${var.name}-frontend"
  force_destroy = true
  tags          = var.tags
}

# ---- Guard rails ------------------------------------------------------------
# A check block validates the whole configuration and reports a warning
# (it does not stop the apply) - great for "this combination makes no sense".
check "kafka_configured" {
  assert {
    condition     = var.enable_msk || var.kafka_bootstrap_servers != ""
    error_message = "enable_msk is false and kafka_bootstrap_servers is empty: the apps will have no Kafka."
  }
}
