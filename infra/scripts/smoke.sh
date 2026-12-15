#!/usr/bin/env bash
# Smoke test of the deployed LocalStack infrastructure. Exit code = number of failures.
#   infra/scripts/smoke.sh
# Uses: aws CLI (pointed at LocalStack by lib.sh), psql (host binary or the
# postgres Docker image), curl, python3.
source "$(dirname "$0")/lib.sh"
set +e # count failures instead of stopping at the first one
FAILURES=0
NAME=fsp-localstack
check() { # check "<description>" <command...>
  local desc=$1; shift
  if "$@" >/dev/null 2>&1; then ok "$desc"; else fail "$desc"; fi
}
eq() { [[ "$1" == "$2" ]]; }

log "LocalStack"
check "health endpoint answers" curl -sf "$AWS_ENDPOINT_URL/_localstack/health"

log "Network"
VPC=$(aws ec2 describe-vpcs --filters "Name=tag:Name,Values=$NAME-vpc" --query 'Vpcs[0].VpcId' --output text)
check "VPC $VPC exists" eq "${VPC:0:4}" "vpc-"
check "4 subnets (2 public, 2 private)" eq "$(aws ec2 describe-subnets --filters Name=vpc-id,Values="$VPC" --query 'length(Subnets)')" "4"
DB_SG=$(aws ec2 describe-security-groups --filters Name=group-name,Values="$NAME-db" --query 'SecurityGroups[0].GroupId' --output text)
APP_SG=$(aws ec2 describe-security-groups --filters Name=group-name,Values="$NAME-app" --query 'SecurityGroups[0].GroupId' --output text)
RULES=$(aws ec2 describe-security-group-rules --filters Name=group-id,Values="$DB_SG" --query 'SecurityGroupRules[?!IsEgress].[FromPort,ToPort,CidrIpv4,ReferencedGroupInfo.GroupId]' --output text)
check "DB SG: exactly one ingress rule, 5432 from app SG only" \
  python3 -c "import sys; r='''$RULES'''.split(); sys.exit(0 if r[:3]==['5432','5432','None'] and r[3].endswith('$APP_SG') and len(r)==4 else 1)"

log "RDS"
read -r STATUS PUBLIC ENC VERSION HOST PORT <<<"$(aws rds describe-db-instances --db-instance-identifier "$NAME-postgres" \
  --query 'DBInstances[0].[DBInstanceStatus,PubliclyAccessible,StorageEncrypted,EngineVersion,Endpoint.Address,Endpoint.Port]' --output text)"
check "instance available" eq "$STATUS" "available"
check "not publicly accessible" eq "$PUBLIC" "False"
check "storage encrypted" eq "$ENC" "True"
echo "     engine $VERSION at $HOST:$PORT"

MASTER_PW=$(secret_json "$(tf_out rds_master_secret_arn)" password)
psql_run() { # psql_run <user> <password> <db> <sql>
  if command -v psql >/dev/null; then
    PGPASSWORD=$2 psql -h "$HOST" -p "$PORT" -U "$1" -d "$3" -tAc "$4"
  else
    docker run --rm --network host -e PGPASSWORD="$2" postgres:18-alpine psql -h "$HOST" -p "$PORT" -U "$1" -d "$3" -tAc "$4"
  fi
}
DBS=$(psql_run amigoscode "$MASTER_PW" postgres "select string_agg(datname, ',' order by datname) from pg_database where not datistemplate")
echo "     databases: $DBS"
check "master can log in, databases customer + notification exist" python3 -c "import sys; d='$DBS'.split(','); sys.exit(0 if {'customer','notification'} <= set(d) else 1)"
for svc in api notification; do
  ARN=$(tf_json db_secret_arns | python3 -c "import json,sys;print(json.load(sys.stdin)['$svc'])")
  U=$(secret_json "$ARN" username); P=$(secret_json "$ARN" password); D=$(secret_json "$ARN" dbname)
  check "$svc role '$U' can log in to '$D' with its secret" psql_run "$U" "$P" "$D" "select 1"
  MIG=$(psql_run "$U" "$P" "$D" "select coalesce(max(version),'none') from flyway_schema_history" 2>/dev/null)
  echo "     $D flyway version: ${MIG:-not migrated yet (start the app)}"
done

log "S3"
B=$(tf_out customer_bucket)
check "bucket $B versioning Enabled" eq "$(aws s3api get-bucket-versioning --bucket "$B" --query Status --output text)" "Enabled"
check "bucket encrypted (AES256)" eq "$(aws s3api get-bucket-encryption --bucket "$B" --query 'ServerSideEncryptionConfiguration.Rules[0].ApplyServerSideEncryptionByDefault.SSEAlgorithm' --output text)" "AES256"
check "public access fully blocked" eq "$(aws s3api get-public-access-block --bucket "$B" --query 'PublicAccessBlockConfiguration.[BlockPublicAcls,IgnorePublicAcls,BlockPublicPolicy,RestrictPublicBuckets]' --output text)" "True	True	True	True"

log "Secrets Manager / SSM"
JWT_LEN=$(aws secretsmanager get-secret-value --secret-id "$(tf_out jwt_secret_arn)" --query SecretString --output text | tr -d '\n' | wc -c | tr -d ' ')
check "JWT secret is >= 32 chars (HS256)" test "$JWT_LEN" -ge 32
check "SSM /$NAME/kafka/bootstrap-servers set" aws ssm get-parameter --name "/$NAME/kafka/bootstrap-servers"
check "SSM /$NAME/db/customer/jdbc-url set" aws ssm get-parameter --name "/$NAME/db/customer/jdbc-url"

log "IAM"
check "api task role exists" aws iam get-role --role-name "$NAME-api-task"
check "notification task role exists" aws iam get-role --role-name "$NAME-notification-task"

log "ECS / ECR / ALB"
if ALB=$(tf_out alb_dns_name 2>/dev/null) && [[ -n "$ALB" && "$ALB" != "null" ]]; then
  check "ECS cluster ACTIVE" eq "$(aws ecs describe-clusters --clusters "$NAME-cluster" --query 'clusters[0].status' --output text)" "ACTIVE"
  check "ECR repo amigoscode/amigoscode-api" aws ecr describe-repositories --repository-names amigoscode/amigoscode-api
  check "ALB default route returns 404" eq "$(curl -s -o /dev/null -w '%{http_code}' "http://$ALB:4566/does-not-exist")" "404"
  echo "     ECS running tasks: api=$(aws ecs describe-services --cluster "$NAME-cluster" --services api --query 'services[0].runningCount' --output text) notification=$(aws ecs describe-services --cluster "$NAME-cluster" --services notification --query 'services[0].runningCount' --output text)"
else
  echo "     (ECS disabled)"
fi

log "Optional services (only when applied with TF_VAR_enable_assistant / TF_VAR_enable_realtime)"
if [[ "$(tf_json anthropic_api_key_secret_name 2>/dev/null || echo null)" != "null" ]]; then
  check "database assistant exists" python3 -c "import sys; sys.exit(0 if 'assistant' in '$DBS'.split(',') else 1)"
  ARN=$(tf_json db_secret_arns | python3 -c "import json,sys;print(json.load(sys.stdin)['assistant'])")
  U=$(secret_json "$ARN" username); P=$(secret_json "$ARN" password)
  check "assistant role '$U' can log in to 'assistant'" psql_run "$U" "$P" assistant "select 1"
  check "pgvector extension installed in 'assistant'" eq "$(psql_run "$U" "$P" assistant "select count(*) from pg_extension where extname = 'vector'")" "1"
  check "secret $(tf_out anthropic_api_key_secret_name) exists" aws secretsmanager describe-secret --secret-id "$(tf_out anthropic_api_key_secret_name)"
  check "ECS service assistant exists" eq "$(aws ecs describe-services --cluster "$NAME-cluster" --services assistant --query 'services[0].status' --output text)" "ACTIVE"
else
  echo "     assistant: not enabled"
fi
if [[ "$(tf_json service_discovery_namespace 2>/dev/null || echo null)" != "null" ]]; then
  for svc in event-gateway event-analytics; do
    check "ECR repo amigoscode/$svc" aws ecr describe-repositories --repository-names "amigoscode/$svc"
    check "ECS service $svc exists" eq "$(aws ecs describe-services --cluster "$NAME-cluster" --services "$svc" --query 'services[0].status' --output text)" "ACTIVE"
  done
  NS_ID=$(aws servicediscovery list-namespaces --query "Namespaces[?Name=='$(tf_out service_discovery_namespace)'].Id | [0]" --output text 2>/dev/null)
  check "Cloud Map namespace $(tf_out service_discovery_namespace) ($NS_ID)" test -n "$NS_ID" -a "$NS_ID" != "None"
  check "no ALB target group on gRPC port 50051" eq "$(aws elbv2 describe-target-groups --query 'length(TargetGroups[?Port==`50051`])' --output text)" "0"
else
  echo "     realtime: not enabled"
fi

log "Apps (optional: started by run-apps-local.sh)"
for p in "${API_PORT:-18080}" "${NOTIFICATION_PORT:-18081}"; do
  if curl -sf "http://localhost:$p/actuator/health" >/dev/null; then ok "app on :$p is UP"; else echo "     app on :$p not running (skipped)"; fi
done

echo
if [[ $FAILURES -eq 0 ]]; then ok "all checks passed"; else fail "$FAILURES check(s) failed"; fi
exit "$FAILURES"
