#!/usr/bin/env bash
# Start LocalStack (+ fallback Kafka) and create all infrastructure with Terraform.
#   infra/scripts/up.sh            # start + init + apply
#   SKIP_APPLY=1 infra/scripts/up.sh   # only start the containers
#   TF_VAR_enable_assistant=true TF_VAR_enable_realtime=true infra/scripts/up.sh
#                                      # + the optional services (README "Optional services")
source "$(dirname "$0")/lib.sh"

: "${LOCALSTACK_AUTH_TOKEN:?LOCALSTACK_AUTH_TOKEN must be set (LocalStack Pro is needed for RDS/ECS/ECR/ELBv2)}"

log "Starting LocalStack Pro + Kafka (docker compose)"
docker compose -f "$COMPOSE_FILE" up -d
wait_for_localstack
curl -s "$AWS_ENDPOINT_URL/_localstack/info" | python3 -c 'import json,sys; i=json.load(sys.stdin); print("     LocalStack", i["version"], i["edition"])'

if [[ "${SKIP_APPLY:-0}" == "1" ]]; then exit 0; fi

log "terraform init"
terraform -chdir="$TF_DIR" init -input=false

log "terraform apply"
terraform -chdir="$TF_DIR" apply -input=false -auto-approve

log "Outputs"
terraform -chdir="$TF_DIR" output
