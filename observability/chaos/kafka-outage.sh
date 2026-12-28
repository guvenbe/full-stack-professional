#!/usr/bin/env bash
# Chaos drill (Chapter 16): take Kafka away, watch the outbox absorb the writes,
# watch the OutboxBacklog alert fire, bring Kafka back, watch the backlog drain.
#
#   ./observability/chaos/kafka-outage.sh              # 90s outage
#   OUTAGE_SECONDS=120 ./observability/chaos/kafka-outage.sh
#
# Needs the full stack:  docker compose -p fsp-obs -f docker-compose.yml -f docker-compose.observability.yml up -d
set -euo pipefail

PROJECT=${PROJECT:-fsp-obs}
COMPOSE=(docker compose -p "$PROJECT" -f docker-compose.yml -f docker-compose.observability.yml)
API=${API:-http://localhost:8088}
PROM=${PROM:-http://localhost:9090}
OUTAGE_SECONDS=${OUTAGE_SECONDS:-90}

backlog() {
  # ask Prometheus (inside otel-lgtm) for the two gauges our alert uses
  local pending age
  pending=$(curl -s "$PROM/api/v1/query" --data-urlencode 'query=sum(outbox_pending)' | sed -E 's/.*"value":\[[^,]*,"([^"]*)".*/\1/')
  age=$(curl -s "$PROM/api/v1/query" --data-urlencode 'query=max(outbox_oldest_age_seconds)' | sed -E 's/.*"value":\[[^,]*,"([^"]*)".*/\1/')
  echo "$(date +%T)  outbox_pending=${pending:-?}  oldest_age_seconds=${age:-?}"
}

register() {
  curl -s -o /dev/null -w "%{http_code}" -X POST "$API/api/v1/customers" -H 'Content-Type: application/json' \
    -d "{\"name\":\"Chaos $1\",\"email\":\"chaos-$1-$(date +%s)@amigoscode.com\",\"password\":\"password\",\"age\":33,\"gender\":\"FEMALE\"}"
}

echo "== T0: stopping Kafka"
"${COMPOSE[@]}" stop kafka

echo "== registering customers while Kafka is down (the API keeps answering 200: that's the outbox at work)"
end=$((SECONDS + OUTAGE_SECONDS)); i=0
while ((SECONDS < end)); do
  i=$((i + 1)); echo "register #$i -> HTTP $(register "$i")"; backlog; sleep 10
done

echo "== T0+${OUTAGE_SECONDS}s: starting Kafka again"
"${COMPOSE[@]}" start kafka

echo "== watching the backlog drain"
for _ in $(seq 1 9); do backlog; sleep 10; done

cat <<'EOF'
Done. In Grafana (http://localhost:3001):
  - Dashboard "Full Stack Professional" -> Outbox row: pending climbs, then drops to 0
  - Alerting -> Alert rules -> OutboxBacklog: Normal -> Pending -> Firing -> Normal
  - docker compose -p fsp-obs logs alert-webhook   (the firing + resolved notifications)
Pending can take up to app.outbox.relay.max-backoff (60s) to reach 0 after recovery:
failed rows wait out their backoff before the next try. They are never dropped. To watch:
  docker exec postgres psql -U amigoscode -d customer \
    -c "SELECT event_type, attempts, next_attempt_at FROM outbox_event WHERE published_at IS NULL"
EOF
