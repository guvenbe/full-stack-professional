# Thin root module: everything interesting happens in ../../stack.
module "stack" {
  source = "../../stack"

  name                    = var.name
  region                  = var.region
  lab_mode                = true # fast destroy: no snapshots, no recovery windows
  rds_engine_version      = var.rds_engine_version
  rds_require_ssl         = false     # LocalStack Postgres has no TLS
  db_locale               = "C.UTF-8" # en_US.UTF-8 is not installed in LocalStack's Postgres
  customer_bucket_name    = "${var.name}-customer-images"
  enable_msk              = var.enable_msk
  kafka_bootstrap_servers = var.kafka_bootstrap_servers
  enable_ecs              = var.enable_ecs
  ecs_assign_public_ip    = true # no NAT gateway in the lab
  ecs_desired_count       = var.ecs_desired_count
  enable_frontend         = var.enable_frontend

  # optional services, see infra/README.md "Optional services"
  enable_assistant          = var.enable_assistant
  enable_pgvector_extension = var.enable_pgvector_extension
  enable_realtime           = var.enable_realtime
}
