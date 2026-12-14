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
# -----------------------------------------------------------------------------

locals {
  recovery_window = var.lab_mode ? 0 : 7

  kafka_bootstrap = var.enable_msk ? module.msk[0].bootstrap_brokers : var.kafka_bootstrap_servers

  # the two Spring Boot services and the databases/roles they own
  db_services = {
    api          = { database = "customer", role = "customer_svc" }
    notification = { database = "notification", role = "notification_svc" }
  }
}

# ---- 1. Network -------------------------------------------------------------
module "network" {
  source = "../modules/network"

  name     = var.name
  vpc_cidr = var.vpc_cidr
  tags     = var.tags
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

  parameters = {
    "db/host"                  = module.rds.address
    "db/port"                  = tostring(module.rds.port)
    "db/customer/jdbc-url"     = module.db_bootstrap.jdbc_urls["api"]
    "db/notification/jdbc-url" = module.db_bootstrap.jdbc_urls["notification"]
    "kafka/bootstrap-servers"  = local.kafka_bootstrap
    "s3/customer-bucket"       = module.s3.bucket_name
  }
}

module "iam" {
  source = "../modules/iam"

  name               = var.name
  bucket_arn         = module.s3.bucket_arn
  jwt_secret_arn     = module.secrets.jwt_secret_arn
  db_secret_arns     = module.db_bootstrap.secret_arns
  ssm_parameter_arns = values(module.secrets.parameter_arns)
  tags               = var.tags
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
  tags                      = var.tags

  services = {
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
