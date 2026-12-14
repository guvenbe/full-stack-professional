#!/usr/bin/env bash
# Build the React app against the ALB and upload it to the S3 website bucket.
#   infra/scripts/deploy-frontend.sh
# Both API base URLs point at the ALB: path-based listener rules send
# /api/v1/customers|auth to the api and /api/v1/notifications to the
# notification-service, so the browser only needs ONE origin.
source "$(dirname "$0")/lib.sh"

ALB_URL="http://$(tf_out alb_dns_name):4566"   # LocalStack serves every ALB on the edge port
BUCKET="$(tf_out frontend_bucket)"
OUT_DIR="${OUT_DIR:-$INFRA_DIR/.run/react-dist}"

log "Building frontend/react with VITE_API_BASE_URL=$ALB_URL"
# --outDir outside the project: the build never touches frontend/react/dist
(cd "$REPO_DIR/frontend/react" &&
  VITE_API_BASE_URL="$ALB_URL" VITE_NOTIFICATION_API_BASE_URL="$ALB_URL" \
    npx --no-install vite build --outDir "$OUT_DIR" --emptyOutDir)

log "Uploading to s3://$BUCKET"
aws s3 sync "$OUT_DIR" "s3://$BUCKET" --delete
# index.html must never be cached, hashed assets may be cached forever
aws s3 cp "$OUT_DIR/index.html" "s3://$BUCKET/index.html" --cache-control "no-cache"

ok "Website: http://$BUCKET.s3-website.localhost.localstack.cloud:4566/"
