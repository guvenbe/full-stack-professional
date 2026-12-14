#!/usr/bin/env bash
# Poison pill drill (Chapter 16): publish a record the notification-service cannot parse.
# Expected: ErrorHandlingDeserializer -> DefaultErrorHandler -> straight to customer.events.DLT
# (no retries for a DeserializationException) -> notifications_dlt_total +1 -> the
# DeadLetterMessages alert fires within a minute or two -> a POST shows up in the webhook logs.
#
#   ./observability/chaos/poison-pill.sh            # 1 bad record
#   COUNT=5 ./observability/chaos/poison-pill.sh    # 5 bad records
#   KAFKA_CONTAINER=fsp-obs-kafka ./observability/chaos/poison-pill.sh
set -euo pipefail

KAFKA_CONTAINER=${KAFKA_CONTAINER:-kafka}
TOPIC=${TOPIC:-customer.events}
COUNT=${COUNT:-1}

for i in $(seq 1 "$COUNT"); do
  # key:value, the value is deliberately NOT valid JSON
  echo "poison-$i:{\"eventId\": not-json-at-all $i"
done | docker exec -i "$KAFKA_CONTAINER" /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:9092 --topic "$TOPIC" \
  --property parse.key=true --property key.separator=:

echo "Sent $COUNT poison pill(s) to $TOPIC."
echo "Watch:  docker exec $KAFKA_CONTAINER /opt/kafka/bin/kafka-console-consumer.sh \\"
echo "          --bootstrap-server localhost:9092 --topic $TOPIC.DLT --from-beginning --property print.key=true"
echo "Loki:   {service_name=\"notification-service\"} |= \"customer.events.DLT\""
echo "Prom:   increase(notifications_dlt_total[5m])"
