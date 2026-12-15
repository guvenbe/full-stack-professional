output "task_role_arns" {
  description = "service => IAM task role ARN"
  value = merge(
    {
      api          = aws_iam_role.api.arn
      notification = aws_iam_role.notification.arn
    },
    { for k, r in aws_iam_role.extra : k => r.arn },
  )
}

output "api_policy_json" {
  description = "Rendered policy of the api role (handy for review and tests)."
  value       = data.aws_iam_policy_document.api.json
}

output "extra_policy_json" {
  description = "service => rendered policy of each extra role (for review and tests)."
  value       = { for k, d in data.aws_iam_policy_document.extra : k => d.json }
}
