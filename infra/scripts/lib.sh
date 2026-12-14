#!/usr/bin/env bash
# Shared helpers for the infra scripts. Source it: `source "$(dirname "$0")/lib.sh"`.
set -euo pipefail

INFRA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_DIR="$(cd "$INFRA_DIR/.." && pwd)"
TF_DIR="$INFRA_DIR/terraform/envs/localstack"
COMPOSE_FILE="$INFRA_DIR/localstack/docker-compose.yml"

# Plain AWS CLI pointed at LocalStack (same effect as `awslocal`, no extra install).
export AWS_ACCESS_KEY_ID=test
export AWS_SECRET_ACCESS_KEY=test
export AWS_DEFAULT_REGION="${AWS_DEFAULT_REGION:-eu-west-1}"
export AWS_ENDPOINT_URL="${AWS_ENDPOINT_URL:-http://localhost:4566}"
export AWS_PAGER=""

log()  { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m  ✔\033[0m %s\n' "$*"; }
fail() { printf '\033[1;31m  ✘\033[0m %s\n' "$*"; FAILURES=$((${FAILURES:-0} + 1)); }

tf_out() { terraform -chdir="$TF_DIR" output -raw "$1"; }
tf_json() { terraform -chdir="$TF_DIR" output -json "$1"; }

# secret_json <arn> <key>  -> one field of a JSON secret
secret_json() {
  aws secretsmanager get-secret-value --secret-id "$1" --query SecretString --output text |
    python3 -c "import json,sys; print(json.load(sys.stdin)['$2'])"
}

wait_for_localstack() {
  log "Waiting for LocalStack on $AWS_ENDPOINT_URL ..."
  for _ in $(seq 1 60); do
    if curl -sf "$AWS_ENDPOINT_URL/_localstack/health" >/dev/null; then ok "LocalStack is up"; return 0; fi
    sleep 3
  done
  echo "LocalStack did not become healthy" >&2
  return 1
}
