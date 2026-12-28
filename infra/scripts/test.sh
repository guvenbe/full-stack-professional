#!/usr/bin/env bash
# Static checks + unit tests. Needs NO LocalStack and NO AWS account - CI friendly.
#   infra/scripts/test.sh                 # fmt, validate, unit tests
#   INTEGRATION=1 infra/scripts/test.sh   # + integration test against running LocalStack
source "$(dirname "$0")/lib.sh"
TF="$INFRA_DIR/terraform"

log "terraform fmt -check"
terraform fmt -check -recursive "$TF" && ok "formatting"

for env in localstack aws; do
  log "terraform validate envs/$env"
  terraform -chdir="$TF/envs/$env" init -backend=false -input=false >/dev/null
  terraform -chdir="$TF/envs/$env" validate
done

for m in network rds s3 iam; do
  log "terraform test modules/$m (unit, mocked)"
  terraform -chdir="$TF/modules/$m" init -input=false >/dev/null
  terraform -chdir="$TF/modules/$m" test -filter=tests/unit.tftest.hcl
done

log "terraform test stack (optional services, mocked)"
terraform -chdir="$TF/stack" init -input=false >/dev/null
terraform -chdir="$TF/stack" test

if [[ "${INTEGRATION:-0}" == "1" ]]; then
  log "terraform test modules/rds (integration, LocalStack)"
  terraform -chdir="$TF/modules/rds" test -filter=tests/integration.tftest.hcl
fi
ok "all Terraform checks passed"
