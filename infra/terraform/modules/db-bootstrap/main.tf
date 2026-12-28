# -----------------------------------------------------------------------------
# DB bootstrap module - things INSIDE the PostgreSQL server
#
# RDS can only create ONE database at launch (db_name). Our system needs two:
#   customer      (backend)              <- created by RDS
#   notification  (notification-service) <- created here
#
# We use the cyrilgdn/postgresql provider rather than a null_resource + psql:
#   * it is declarative: Terraform knows the DB/roles exist, shows drift in
#     `plan`, and removes them on `destroy`;
#   * no psql binary needed on the machine running Terraform;
#   * a provisioner runs once and is invisible to plan - a last resort.
# The provider block itself lives in the root module (envs/localstack) because
# providers should be configured by the caller, not inside reusable modules.
#
# Least privilege inside the DB: each service gets its own login role that can
# only work in its own database; the master user is for admins/Terraform only.
# Optionally (services[*].extensions) it also creates Postgres extensions such
# as pgvector in a service database.
# -----------------------------------------------------------------------------

resource "random_password" "service" {
  for_each = var.services

  length  = 32
  special = false # avoids URL/JDBC escaping headaches
}

resource "postgresql_role" "service" {
  for_each = var.services

  name     = each.value.role
  login    = true
  password = random_password.service[each.key].result

  # On destroy the provider runs REASSIGN/DROP OWNED only in the database it is
  # connected to ("postgres"). The api role owns the tables Flyway created in
  # the initial "customer" database, so DROP ROLE would fail with
  # "role cannot be dropped because some objects depend on it".
  # That database lives and dies with the RDS instance, so we just forget the
  # role on destroy and let the instance deletion clean it up.
  # (notification_svc is fine: its database is dropped before the role.)
  skip_drop_role = each.value.database == var.initial_database
}

# Databases other than the initial one; the service role becomes the OWNER,
# so Flyway (running as that role) may create tables in the public schema.
resource "postgresql_database" "service" {
  for_each = { for k, v in var.services : k => v if v.database != var.initial_database }

  name       = each.value.database
  owner      = postgresql_role.service[each.key].name
  encoding   = "UTF8"
  lc_collate = var.db_locale
  lc_ctype   = var.db_locale
  template   = "template0"
}

# New databases let PUBLIC (= every role) CONNECT by default. Revoke that, so
# customer_svc cannot even open a session on the notification database.
# An empty privileges list means "revoke everything" for that role.
resource "postgresql_grant" "revoke_public_connect" {
  for_each = postgresql_database.service

  database    = each.value.name
  role        = "public"
  object_type = "database"
  privileges  = []
}

# The initial database is owned by the master user, so we GRANT instead:
# CONNECT/CREATE/TEMP on the database ...
resource "postgresql_grant" "initial_db" {
  for_each = { for k, v in var.services : k => v if v.database == var.initial_database }

  database    = each.value.database
  role        = postgresql_role.service[each.key].name
  object_type = "database"
  privileges  = ["CONNECT", "CREATE", "TEMPORARY"]
}

# ... and USAGE/CREATE on schema public (PostgreSQL 15+ no longer lets every
# user create objects in public by default).
resource "postgresql_grant" "initial_db_public_schema" {
  for_each = { for k, v in var.services : k => v if v.database == var.initial_database }

  database    = each.value.database
  role        = postgresql_role.service[each.key].name
  schema      = "public"
  object_type = "schema"
  privileges  = ["CREATE", "USAGE"]
}

# One secret per service, in the JSON shape the AWS Secrets Manager JDBC driver
# (jdbc-secretsmanager:postgresql://...) and the RDS console understand.
resource "aws_secretsmanager_secret" "service_db" {
  for_each = var.services

  name                    = "${var.name}/db/${each.key}"
  description             = "PostgreSQL credentials of ${each.key} (database ${each.value.database})"
  recovery_window_in_days = var.secret_recovery_window_days
  tags                    = var.tags
}

resource "aws_secretsmanager_secret_version" "service_db" {
  for_each = var.services

  secret_id = aws_secretsmanager_secret.service_db[each.key].id
  secret_string = jsonencode({
    engine   = "postgres"
    host     = var.db_host
    port     = var.db_port
    dbname   = each.value.database
    username = postgresql_role.service[each.key].name
    password = random_password.service[each.key].result
  })
}

# ---- Extensions (optional, e.g. pgvector for assistant-service) --------------
# Flattened to one entry per (service, extension): key "assistant/vector".
locals {
  extensions = merge([
    for k, v in var.services : {
      for ext in v.extensions : "${k}/${ext}" => { service = k, database = v.database, extension = ext }
    }
  ]...)

  # databases (created above) that need the admin user to connect for CREATE EXTENSION
  extension_databases = { for k, v in var.services : k => v if length(v.extensions) > 0 && v.database != var.initial_database }
}

# PUBLIC lost CONNECT above, and the admin (RDS master) is not the owner, so it
# could no longer open a session on the service database. Grant it back to
# the admin only. (The provider temporarily assumes the owner role to grant.)
resource "postgresql_grant" "admin_extension_access" {
  for_each = local.extension_databases

  database    = postgresql_database.service[each.key].name
  role        = var.admin_role
  object_type = "database"
  privileges  = ["CONNECT", "CREATE"]

  lifecycle {
    precondition {
      condition     = var.admin_role != null
      error_message = "admin_role must be set when a service lists extensions."
    }
  }

  depends_on = [postgresql_grant.revoke_public_connect]
}

# CREATE EXTENSION as the admin: on RDS only rds_superuser may create pgvector
# (it is not a "trusted" extension), so the app's own Flyway
# `CREATE EXTENSION IF NOT EXISTS vector` becomes a no-op.
resource "postgresql_extension" "this" {
  for_each = local.extensions

  name         = each.value.extension
  database     = try(postgresql_database.service[each.value.service].name, each.value.database)
  drop_cascade = var.extension_drop_cascade

  depends_on = [postgresql_grant.admin_extension_access]
}
