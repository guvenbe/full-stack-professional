output "bucket_name" {
  description = "Upload target for the React build."
  value       = aws_s3_bucket.this.bucket
}

output "website_endpoint" {
  description = "S3 website endpoint (real AWS: http://<bucket>.s3-website-<region>.amazonaws.com)."
  value       = aws_s3_bucket_website_configuration.this.website_endpoint
}
