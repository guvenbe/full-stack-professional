# -----------------------------------------------------------------------------
# Secrets & configuration module
#
#   Secrets Manager -> things that must stay secret and may be rotated
#                      (JWT signing key shared by backend + notification-service)
#   SSM Parameter Store -> plain configuration (endpoints, bucket names).
#                      Free for standard parameters, versioned, IAM-controlled.
# -----------------------------------------------------------------------------

# random_password is "sensitive": Terraform hides it in plan output.
# NOTE: it IS stored in the state file - protect your state (encrypted S3
# backend with restricted access) exactly like you would protect the secret.
resource "random_password" "jwt" {
  length  = var.jwt_secret_length
  special = false
}

resource "aws_secretsmanager_secret" "jwt" {
  name                    = "${var.name}/jwt-secret"
  description             = "HS256 key used by amigoscode-api to sign and notification-service to verify JWTs"
  recovery_window_in_days = var.secret_recovery_window_days
  tags                    = var.tags
}

resource "aws_secretsmanager_secret_version" "jwt" {
  secret_id     = aws_secretsmanager_secret.jwt.id
  secret_string = random_password.jwt.result
}

resource "aws_ssm_parameter" "config" {
  for_each = var.parameters

  name        = "/${var.name}/${each.key}"
  description = "Managed by Terraform"
  type        = "String"
  value       = each.value
  tags        = var.tags
}
