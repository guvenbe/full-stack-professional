#!/usr/bin/env bash
# Destroy the Terraform resources, then stop and remove the LocalStack + Kafka containers.
#   infra/scripts/down.sh                       # destroy + stop
#   KEEP_CONTAINERS=1 infra/scripts/down.sh     # destroy only
source "$(dirname "$0")/lib.sh"

if curl -sf "$AWS_ENDPOINT_URL/_localstack/health" >/dev/null; then
  log "terraform destroy"
  # Do NOT swallow a failure here: if destroy fails, the state file is the only
  # record of what still exists. Fix the error and run down.sh again.
  terraform -chdir="$TF_DIR" destroy -input=false -auto-approve
else
  log "LocalStack is not running - nothing to destroy"
fi

if [[ "${KEEP_CONTAINERS:-0}" != "1" ]]; then
  log "Stopping containers"
  docker compose -f "$COMPOSE_FILE" down
  # LocalStack runs with PERSISTENCE=0: once the container is gone, every
  # resource is gone, and a leftover state file would describe a world that
  # no longer exists. Only now is it safe to delete it.
  rm -f "$TF_DIR"/terraform.tfstate "$TF_DIR"/terraform.tfstate.backup
fi
