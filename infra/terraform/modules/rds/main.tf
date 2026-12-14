# -----------------------------------------------------------------------------
# RDS PostgreSQL module
#
#   aws_db_subnet_group     -> which (private) subnets the instance may live in
#   aws_db_parameter_group  -> postgresql.conf settings, managed as code
#   aws_db_instance         -> the database server itself
#
# The master password is never written in Terraform code or state:
# manage_master_user_password = true tells RDS to generate it and store it in a
# Secrets Manager secret that RDS owns (and can rotate). We only get the ARN.
# -----------------------------------------------------------------------------

locals {
  # "17" or "17.5" -> "17" -> parameter group family "postgres17"
  major_version = split(".", var.engine_version)[0]
}

resource "aws_db_subnet_group" "this" {
  name        = "${var.name}-db-subnets"
  description = "Private subnets for ${var.name} PostgreSQL"
  subnet_ids  = var.subnet_ids
  tags        = var.tags
}

resource "aws_db_parameter_group" "this" {
  # name_prefix + create_before_destroy: changing the family (major upgrade)
  # creates a new group first, switches the instance, then deletes the old one.
  name_prefix = "${var.name}-pg${local.major_version}-"
  family      = "postgres${local.major_version}"
  description = "PostgreSQL ${local.major_version} settings for ${var.name}"

  parameter {
    name  = "rds.force_ssl"
    value = var.require_ssl ? "1" : "0"
  }

  parameter {
    # log every statement slower than 500 ms - cheap observability
    name  = "log_min_duration_statement"
    value = "500"
  }

  parameter {
    name  = "log_connections"
    value = "1"
  }

  tags = var.tags

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_db_instance" "this" {
  identifier = "${var.name}-postgres"

  engine                     = "postgres"
  engine_version             = var.engine_version
  auto_minor_version_upgrade = true
  instance_class             = var.instance_class

  allocated_storage     = var.allocated_storage
  max_allocated_storage = var.max_allocated_storage
  storage_type          = "gp3"
  storage_encrypted     = true # at-rest encryption with the AWS-managed aws/rds KMS key

  db_name  = var.db_name
  username = var.master_username

  # RDS generates the password and keeps it in Secrets Manager.
  # Output: aws_db_instance.this.master_user_secret[0].secret_arn
  manage_master_user_password = true

  db_subnet_group_name   = aws_db_subnet_group.this.name
  vpc_security_group_ids = var.security_group_ids
  parameter_group_name   = aws_db_parameter_group.this.name
  publicly_accessible    = false # no public IP, only reachable inside the VPC
  # port is left unset on purpose: AWS defaults to 5432, while LocalStack maps
  # each instance to its own host port (4510-4559). Reading the computed value
  # back from the API keeps the outputs right in both worlds.

  multi_az                  = var.multi_az
  backup_retention_period   = var.backup_retention_days
  deletion_protection       = var.deletion_protection
  skip_final_snapshot       = var.skip_final_snapshot
  final_snapshot_identifier = var.skip_final_snapshot ? null : "${var.name}-postgres-final"
  copy_tags_to_snapshot     = true

  # Apply changes now rather than in the next maintenance window (fine for a course;
  # in prod you may prefer the window to avoid restarts during business hours).
  apply_immediately = true

  tags = var.tags
}
