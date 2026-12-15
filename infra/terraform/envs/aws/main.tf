# Same stack as LocalStack - only the knobs differ.
# NOT applied in the course: this would create billable resources (see README cost table).
module "stack" {
  source = "../../stack"

  name                 = "fsp-${var.environment}"
  region               = var.region
  lab_mode             = false # deletion protection, final snapshot, secret recovery window
  rds_engine_version   = "18"
  rds_instance_class   = "db.t4g.micro"
  rds_multi_az         = true
  rds_require_ssl      = true
  customer_bucket_name = var.customer_bucket_name
  enable_msk           = true
  enable_ecs           = true
  ecs_assign_public_ip = false # tasks in private subnets ...
  image_tag            = var.image_tag
  enable_frontend      = true # real AWS: put CloudFront + OAC in front instead (see notes)

  # optional services, see infra/README.md "Optional services"
  enable_assistant          = var.enable_assistant
  enable_pgvector_extension = var.enable_pgvector_extension
  enable_realtime           = var.enable_realtime
}

# ... which then need a way to reach ECR/Secrets Manager/CloudWatch:
# either the network module's NAT gateway (enable_nat_gateway = true) or VPC
# interface endpoints. Left as an exercise; see infra/README.md.
