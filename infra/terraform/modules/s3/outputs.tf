output "bucket_name" {
  description = "Name of the bucket (pass to the backend as aws.s3.buckets.customer)."
  value       = aws_s3_bucket.this.bucket
}

output "bucket_arn" {
  description = "ARN of the bucket (used in IAM policies)."
  value       = aws_s3_bucket.this.arn
}
