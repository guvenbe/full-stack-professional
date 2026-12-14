package com.amigoscode.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Backlog gauges for the outbox: {@code outbox.pending} (rows not yet relayed),
 * {@code outbox.retrying} (those of them that already failed at least once and now wait out
 * their backoff) and {@code outbox.oldest.age.seconds} (how long the oldest row has been waiting).
 * <p>
 * The relay never gives up on a row, so "stuck" shows up here, not as a silently skipped row:
 * {@code retrying > 0} for a long time plus a growing oldest age means Kafka is still away,
 * or one row keeps failing for a reason of its own (look for its id in the error logs).
 * <p>
 * A gauge is a <i>sampled</i> value: Micrometer calls the gauge function whenever it exports
 * (every 10s here). We deliberately do NOT run SQL inside that callback - it runs on the
 * exporter thread, and a slow or failing DB would stall every other metric. Instead a small
 * scheduled job refreshes a snapshot and the gauges just read it.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.outbox.relay.enabled", matchIfMissing = true)
public class OutboxMetrics {

    private static final Logger log = LoggerFactory.getLogger(OutboxMetrics.class);

    private final OutboxRepository outboxRepository;
    private final AtomicReference<OutboxRepository.Backlog> snapshot =
            new AtomicReference<>(new OutboxRepository.Backlog(0, 0, 0));

    public OutboxMetrics(OutboxRepository outboxRepository, MeterRegistry registry) {
        this.outboxRepository = outboxRepository;
        Gauge.builder("outbox.pending", snapshot, s -> s.get().pending())
                .description("Outbox rows waiting to be relayed to Kafka")
                .register(registry);
        Gauge.builder("outbox.retrying", snapshot, s -> s.get().retrying())
                .description("Unpublished outbox rows that failed at least once and wait for their next attempt")
                .register(registry);
        Gauge.builder("outbox.oldest.age", snapshot, s -> s.get().oldestAgeSeconds())
                .description("Age of the oldest unpublished outbox row")
                .baseUnit("seconds")      // exported as outbox_oldest_age_seconds
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${app.outbox.metrics-refresh:5s}")
    public void refresh() {
        try {
            snapshot.set(outboxRepository.backlog());
        } catch (DataAccessException e) {
            // keep the last value; the DB being down is visible elsewhere (health, error logs)
            log.warn("Could not refresh outbox backlog metrics: {}", e.getMessage());
        }
    }
}
