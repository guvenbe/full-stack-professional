output "task_role_arns" {
  description = "service => IAM task role ARN"
  value = {
    api          = aws_iam_role.api.arn
    notification = aws_iam_role.notification.arn
  }
}

output "api_policy_json" {
  description = "Rendered policy of the api role (handy for review and tests)."
  value       = data.aws_iam_policy_document.api.json
}
