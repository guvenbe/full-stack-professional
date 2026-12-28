# -----------------------------------------------------------------------------
# IAM module - one task role per service (what the APPLICATION may do)
#
# Least privilege: every statement names exact actions on exact resources.
#   api          : s3 Get/Put on bucket/profile-images/*, read its DB secret,
#                  read the JWT secret, read SSM config
#   notification : read its DB secret, read the JWT secret, read SSM config
#   extra_services (optional, e.g. assistant): read the listed secrets + SSM config
# (The ECS *execution* role - what ECS itself needs to pull images/write logs -
#  lives in the ecs module.)
# -----------------------------------------------------------------------------

# Trust policy: who may assume the role -> ECS tasks.
data "aws_iam_policy_document" "ecs_tasks_assume" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

# ---- api (amigoscode-api) ---------------------------------------------------
data "aws_iam_policy_document" "api" {
  statement {
    sid       = "ProfileImagesReadWrite"
    actions   = ["s3:GetObject", "s3:PutObject"]
    resources = ["${var.bucket_arn}/${var.bucket_prefix}*"]
  }

  statement {
    sid       = "ReadOwnSecrets"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [var.db_secret_arns["api"], var.jwt_secret_arn]
  }

  dynamic "statement" {
    # dynamic block: only emit the statement when there is something to grant
    for_each = length(var.ssm_parameter_arns) > 0 ? [1] : []
    content {
      sid       = "ReadConfig"
      actions   = ["ssm:GetParameter", "ssm:GetParameters"]
      resources = var.ssm_parameter_arns
    }
  }
}

resource "aws_iam_role" "api" {
  name               = "${var.name}-api-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

resource "aws_iam_role_policy" "api" {
  name   = "least-privilege"
  role   = aws_iam_role.api.id
  policy = data.aws_iam_policy_document.api.json
}

# ---- notification-service ---------------------------------------------------
data "aws_iam_policy_document" "notification" {
  statement {
    sid       = "ReadOwnSecrets"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = [var.db_secret_arns["notification"], var.jwt_secret_arn]
  }

  dynamic "statement" {
    for_each = length(var.ssm_parameter_arns) > 0 ? [1] : []
    content {
      sid       = "ReadConfig"
      actions   = ["ssm:GetParameter", "ssm:GetParameters"]
      resources = var.ssm_parameter_arns
    }
  }
}

resource "aws_iam_role" "notification" {
  name               = "${var.name}-notification-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

resource "aws_iam_role_policy" "notification" {
  name   = "least-privilege"
  role   = aws_iam_role.notification.id
  policy = data.aws_iam_policy_document.notification.json
}

# ---- optional extra services (e.g. assistant-service) ------------------------
# Same shape as notification: read exactly the listed secrets + SSM config.
# Empty by default, so the default plan has only the two roles above.
data "aws_iam_policy_document" "extra" {
  for_each = var.extra_services

  statement {
    sid       = "ReadOwnSecrets"
    actions   = ["secretsmanager:GetSecretValue", "secretsmanager:DescribeSecret"]
    resources = each.value.secret_arns
  }

  dynamic "statement" {
    for_each = length(var.ssm_parameter_arns) > 0 ? [1] : []
    content {
      sid       = "ReadConfig"
      actions   = ["ssm:GetParameter", "ssm:GetParameters"]
      resources = var.ssm_parameter_arns
    }
  }
}

resource "aws_iam_role" "extra" {
  for_each = var.extra_services

  name               = "${var.name}-${each.key}-task"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_assume.json
  tags               = var.tags
}

resource "aws_iam_role_policy" "extra" {
  for_each = var.extra_services

  name   = "least-privilege"
  role   = aws_iam_role.extra[each.key].id
  policy = data.aws_iam_policy_document.extra[each.key].json
}
