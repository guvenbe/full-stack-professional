# -----------------------------------------------------------------------------
# Frontend module - S3 static website for the React (Vite) build
#
# The files are uploaded by infra/scripts/deploy-frontend.sh (aws s3 sync),
# not by Terraform: build artifacts change on every build, infrastructure doesn't.
#
# Real AWS: prefer a PRIVATE bucket + CloudFront with Origin Access Control and
# HTTPS. The S3 website endpoint is HTTP-only and needs a public bucket; it is
# used here because it is the simplest thing that works on LocalStack.
# -----------------------------------------------------------------------------

resource "aws_s3_bucket" "this" {
  bucket        = var.bucket_name
  force_destroy = var.force_destroy
  tags          = var.tags
}

resource "aws_s3_bucket_website_configuration" "this" {
  bucket = aws_s3_bucket.this.id

  index_document {
    suffix = "index.html"
  }

  # single page app: unknown paths fall back to index.html (client-side routing)
  error_document {
    key = "index.html"
  }
}

# A website bucket must allow public reads -> explicitly relax the block.
resource "aws_s3_bucket_public_access_block" "this" {
  bucket                  = aws_s3_bucket.this.id
  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = false
  restrict_public_buckets = false
}

data "aws_iam_policy_document" "public_read" {
  statement {
    sid       = "PublicReadGetObject"
    actions   = ["s3:GetObject"]
    resources = ["${aws_s3_bucket.this.arn}/*"]
    principals {
      type        = "*"
      identifiers = ["*"]
    }
  }
}

resource "aws_s3_bucket_policy" "this" {
  bucket     = aws_s3_bucket.this.id
  policy     = data.aws_iam_policy_document.public_read.json
  depends_on = [aws_s3_bucket_public_access_block.this]
}
