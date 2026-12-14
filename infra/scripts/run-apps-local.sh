#!/usr/bin/env bash
# Run the two Spring Boot apps on YOUR machine (java -jar) against the AWS
# resources Terraform created in LocalStack. This is the fallback when ECS
# tasks cannot run (e.g. Docker disk full) - and a nice way to see that the
# apps only need env vars to move from docker-compose to "AWS".
#
#   infra/scripts/run-apps-local.sh          # starts both, logs in infra/.run/
#   infra/scripts/run-apps-local.sh stop
#
# Ports: API_PORT (default 18080), NOTIFICATION_PORT (default 18081).
# Jars:  backend/target/*.jar and notification-service/target/*.jar
#        (build with: mvn -q -DskipTests package in each module).
source "$(dirname "$0")/lib.sh"

RUN_DIR="$INFRA_DIR/.run"
mkdir -p "$RUN_DIR"
API_PORT="${API_PORT:-18080}"
NOTIFICATION_PORT="${NOTIFICATION_PORT:-18081}"
API_JAR="${API_JAR:-$(ls "$REPO_DIR"/backend/target/amigoscode-api-*.jar | head -1)}"
NOTIFICATION_JAR="${NOTIFICATION_JAR:-$(ls "$REPO_DIR"/notification-service/target/notification-service-*.jar | head -1)}"

if [[ "${1:-start}" == "stop" ]]; then
  for svc in api notification; do
    if [[ -f "$RUN_DIR/$svc.pid" ]]; then kill "$(cat "$RUN_DIR/$svc.pid")" 2>/dev/null || true; rm -f "$RUN_DIR/$svc.pid"; ok "stopped $svc"; fi
  done
  exit 0
fi

log "Reading Terraform outputs + secrets"
JDBC_API=$(tf_json jdbc_urls | python3 -c 'import json,sys;print(json.load(sys.stdin)["api"])')
JDBC_NOTIF=$(tf_json jdbc_urls | python3 -c 'import json,sys;print(json.load(sys.stdin)["notification"])')
SECRET_API=$(tf_json db_secret_arns | python3 -c 'import json,sys;print(json.load(sys.stdin)["api"])')
SECRET_NOTIF=$(tf_json db_secret_arns | python3 -c 'import json,sys;print(json.load(sys.stdin)["notification"])')
JWT=$(aws secretsmanager get-secret-value --secret-id "$(tf_out jwt_secret_arn)" --query SecretString --output text)
KAFKA=$(aws ssm get-parameter --name /fsp-localstack/kafka/bootstrap-servers --query Parameter.Value --output text)
BUCKET=$(aws ssm get-parameter --name /fsp-localstack/s3/customer-bucket --query Parameter.Value --output text)

log "Starting amigoscode-api on :$API_PORT"
SERVER_PORT=$API_PORT \
SPRING_DATASOURCE_URL="$JDBC_API" \
SPRING_DATASOURCE_USERNAME="$(secret_json "$SECRET_API" username)" \
SPRING_DATASOURCE_PASSWORD="$(secret_json "$SECRET_API" password)" \
KAFKA_BOOTSTRAP_SERVERS="$KAFKA" \
JWT_SECRET="$JWT" \
AWS_S3_MOCK=false \
AWS_REGION="$AWS_DEFAULT_REGION" \
AWS_S3_BUCKETS_CUSTOMER="$BUCKET" \
AWS_ENDPOINT_URL_S3="http://s3.localhost.localstack.cloud:4566" \
  nohup java -jar "$API_JAR" >"$RUN_DIR/api.log" 2>&1 &
echo $! >"$RUN_DIR/api.pid"

log "Starting notification-service on :$NOTIFICATION_PORT"
SERVER_PORT=$NOTIFICATION_PORT \
SPRING_DATASOURCE_URL="$JDBC_NOTIF" \
SPRING_DATASOURCE_USERNAME="$(secret_json "$SECRET_NOTIF" username)" \
SPRING_DATASOURCE_PASSWORD="$(secret_json "$SECRET_NOTIF" password)" \
KAFKA_BOOTSTRAP_SERVERS="$KAFKA" \
JWT_SECRET="$JWT" \
  nohup java -jar "$NOTIFICATION_JAR" >"$RUN_DIR/notification.log" 2>&1 &
echo $! >"$RUN_DIR/notification.pid"

for svc_port in "api:$API_PORT" "notification:$NOTIFICATION_PORT"; do
  svc=${svc_port%%:*}; port=${svc_port##*:}
  for _ in $(seq 1 60); do
    if curl -sf "http://localhost:$port/actuator/health" >/dev/null; then ok "$svc healthy on :$port"; break; fi
    sleep 2
  done
done
log "Logs: $RUN_DIR/api.log, $RUN_DIR/notification.log   Stop: $0 stop"
