package com.amigoscode.outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Transactional Outbox, read side ("message relay"): polls unpublished rows and
 * sends them to Kafka. Delivery is at-least-once: if the app dies after the send
 * but before the commit, the row is sent again, so consumers must be idempotent
 * (they can dedupe on eventId).
 * <p>
 * Failure policy: a failed send is retried with capped exponential backoff
 * ({@link RetryBackoff}: ~0.5s, 1s, 2s ... then about once a minute), <b>forever</b>. An earlier
 * version gave up after 10 attempts and parked the row, so an 80-second Kafka outage meant a
 * welcome email that never arrived (Chapter 16 tells that story). Ordering per customer is
 * kept by the claim query, see {@link OutboxRepository#lockUnpublishedBatch(int)}.
 * <p>
 * Uses a programmatic {@link TransactionTemplate} instead of {@code @Transactional}:
 * the transaction boundary is visible right here, and there is no proxy /
 * self-invocation pitfall with the {@code @Scheduled} method.
 * <p>
 * Observability: every send runs inside an {@code outbox.relay} Observation whose parent is
 * the trace that WROTE the row (restored from {@code trace_parent}, see {@link OutboxTracing}),
 * so one trace spans HTTP request -&gt; outbox -&gt; Kafka -&gt; notification-service.
 * Counters {@code outbox.published} / {@code outbox.publish.failures} feed the dashboard.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.outbox.relay.enabled", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final OutboxProperties properties;
    private final RetryBackoff backoff;
    private final String topic;
    private final MeterRegistry meterRegistry;
    private final ObservationRegistry observationRegistry;

    public OutboxRelay(OutboxRepository outboxRepository,
                       KafkaTemplate<String, String> kafkaTemplate,
                       PlatformTransactionManager transactionManager,
                       OutboxProperties properties,
                       @Value("${app.kafka.topic.customer-events:customer.events}") String topic,
                       MeterRegistry meterRegistry,
                       ObservationRegistry observationRegistry) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        // READ COMMITTED (PostgreSQL's default) is enough: row locks + SKIP LOCKED
        // give us the mutual exclusion we need between relay instances.
        this.transactionTemplate.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        this.properties = properties;
        this.backoff = RetryBackoff.from(properties.relay());
        this.topic = topic;
        this.meterRegistry = meterRegistry;
        this.observationRegistry = observationRegistry;
    }

    /** fixedDelay: the next run starts poll-interval after the previous one finished. */
    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:500ms}")
    public void relay() {
        Integer sent = transactionTemplate.execute(status -> {
            // at most ONE row per customer: the oldest unpublished one, and only once it is due
            List<OutboxMessage> batch = outboxRepository.lockUnpublishedBatch(properties.batchSize());
            int count = 0;
            for (OutboxMessage message : batch) {
                if (!publish(message)) {
                    // Stop at the first failure. Ordering doesn't need it any more (the batch
                    // holds one row per customer), but one failed send usually means Kafka is
                    // down, and trying the other 99 rows would just wait send-timeout 99 times
                    // while we hold their row locks. They stay due and go first next run.
                    break;
                }
                count++;
            }
            return count;
        });
        if (sent != null && sent > 0) {
            log.debug("Relayed {} outbox event(s) to {}", sent, topic);
        }
    }

    private boolean publish(OutboxMessage message) {
        // A ReceiverContext makes the tracing handler EXTRACT the parent from a carrier,
        // exactly like a Kafka consumer does with record headers. Our carrier is the row.
        ReceiverContext<OutboxMessage> context = new ReceiverContext<>(
                (row, key) -> OutboxTracing.TRACEPARENT.equals(key) ? row.traceParent() : null);
        context.setCarrier(message);
        context.setRemoteServiceName("outbox_event");
        return Observation.createNotStarted("outbox.relay", () -> context, observationRegistry)
                .contextualName("outbox relay " + message.eventType())
                .lowCardinalityKeyValue("event.type", message.eventType())     // 3 values: OK as a label
                .highCardinalityKeyValue("event.id", message.id().toString())  // unique: span attribute only
                .observe(() -> send(message));
    }

    private boolean send(OutboxMessage message) {
        try {
            // Synchronous send: we only mark the row as published once the broker acked it.
            // Holding the row lock during this network call is the price of simplicity;
            // keep batch-size and send-timeout small.
            // The KafkaTemplate observation (spring.kafka.template.observation-enabled) creates a
            // PRODUCER span as a child of the outbox.relay span and writes its traceparent header.
            kafkaTemplate.send(topic, message.aggregateId(), message.payload())
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            outboxRepository.markPublished(message.id());
            counter("outbox.published", "Outbox rows relayed to Kafka", message).increment();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            scheduleRetry(message);
            return false;
        } catch (Exception e) {
            Duration delay = scheduleRetry(message);
            log.error("Failed to relay outbox event {} ({}) to Kafka, attempt {}, will retry in {} ms",
                    message.id(), message.eventType(), message.attempts() + 1, delay.toMillis(), e);
            return false;
        }
    }

    /** Count the failure and hold the row back until its backoff has run out (never for good). */
    private Duration scheduleRetry(OutboxMessage message) {
        Duration delay = backoff.delayAfter(message.attempts() + 1);
        outboxRepository.scheduleRetry(message.id(), delay);
        counter("outbox.publish.failures", "Failed outbox relay attempts", message).increment();
        return delay;
    }

    /** Micrometer caches meters by name + tags, so "building" one per call is cheap. */
    private Counter counter(String name, String description, OutboxMessage message) {
        return Counter.builder(name)
                .description(description)
                .tag("event.type", message.eventType())
                .register(meterRegistry);
    }
}
