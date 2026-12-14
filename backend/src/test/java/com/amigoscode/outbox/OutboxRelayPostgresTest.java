package com.amigoscode.outbox;

import com.amigoscode.AbstractTestcontainers;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The relay against a REAL PostgreSQL (the claim query is where ordering and backoff live,
 * a mocked repository can't prove those). Only Kafka is faked, so we can make it fail on cue.
 * Every test uses fresh random aggregate ids, so rows left behind by other tests don't matter.
 */
class OutboxRelayPostgresTest extends AbstractTestcontainers {

    private static final String TOPIC = "customer.events";

    private final JdbcTemplate jdbcTemplate = getJdbcTemplate();
    private final OutboxRepository repository = new OutboxRepository(jdbcTemplate);
    private final DataSourceTransactionManager transactionManager =
            new DataSourceTransactionManager(jdbcTemplate.getDataSource());

    private final String customerA = "A-" + UUID.randomUUID();
    private final String customerB = "B-" + UUID.randomUUID();

    @BeforeEach
    void setUp() {
        // rows from other test classes in the shared container must not be claimed by our relay
        jdbcTemplate.update("UPDATE outbox_event SET published_at = clock_timestamp() WHERE published_at IS NULL");
    }

    @Test
    void laterRowOfACustomerIsNotClaimedWhileItsOldestRowWaitsOutItsBackoff() {
        UUID a1 = insert(customerA, "CUSTOMER_REGISTERED");
        UUID a2 = insert(customerA, "CUSTOMER_UPDATED");
        UUID b1 = insert(customerB, "CUSTOMER_REGISTERED");
        // a1 failed three times and waits until an hour from now
        jdbcTemplate.update("UPDATE outbox_event SET attempts = 3, next_attempt_at = now() + interval '1 hour' WHERE id = ?", a1);

        // a2 is due, but must NOT overtake a1: only customer B's row is claimable
        assertThat(claim()).containsExactly(b1);

        // once a1's backoff is over, a1 is claimable again, still without a2
        jdbcTemplate.update("UPDATE outbox_event SET next_attempt_at = now() WHERE id = ?", a1);
        assertThat(claim()).containsExactly(a1, b1);
        assertThat(claim()).doesNotContain(a2);
    }

    @Test
    void longKafkaOutageForOneRowIsRiddenOutAndOrderPerCustomerIsKept() throws InterruptedException {
        // Kafka rejects customer A's first event 12 times (the old relay gave up after 10)
        int failuresBeforeRecovery = 12;
        UUID a1 = insert(customerA, "CUSTOMER_REGISTERED");
        UUID a2 = insert(customerA, "CUSTOMER_UPDATED");
        UUID b1 = insert(customerB, "CUSTOMER_REGISTERED");

        AtomicInteger a1Failures = new AtomicInteger();
        List<String> delivered = Collections.synchronizedList(new ArrayList<>());
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(eq(TOPIC), anyString(), anyString())).thenAnswer(call -> {
            String payload = call.getArgument(2);
            if (payload.contains(a1.toString()) && a1Failures.get() < failuresBeforeRecovery) {
                a1Failures.incrementAndGet();
                return CompletableFuture.failedFuture(new RuntimeException("broker down"));
            }
            delivered.add(payload);
            return ack(call.getArgument(1), payload);
        });

        // tiny backoff so the test takes a second, not ten minutes
        OutboxProperties properties = new OutboxProperties(100, Duration.ofSeconds(1), Duration.ofDays(7),
                new OutboxProperties.Relay(true, Duration.ofMillis(10), Duration.ofMillis(50)));
        OutboxRelay relay = new OutboxRelay(repository, kafka, transactionManager, properties, TOPIC,
                new SimpleMeterRegistry(), ObservationRegistry.NOOP);

        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (unpublished() > 0 && System.nanoTime() < deadline) {
            relay.relay();          // what @Scheduled would do every poll-interval
            Thread.sleep(5);
        }

        // eventually published, nothing parked
        assertThat(unpublished()).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT attempts FROM outbox_event WHERE id = ?", Integer.class, a1))
                .isEqualTo(failuresBeforeRecovery);
        // customer A's events in order; customer B wasn't held hostage by A's outage
        assertThat(delivered).hasSize(3);
        assertThat(delivered.get(0)).contains(b1.toString());
        assertThat(delivered.get(1)).contains(a1.toString());
        assertThat(delivered.get(2)).contains(a2.toString());
    }

    private UUID insert(String aggregateId, String eventType) {
        UUID id = UUID.randomUUID();
        // repository.insert is @Transactional(MANDATORY), but this instance is no Spring proxy
        repository.insert(new OutboxMessage(id, "Customer", aggregateId, eventType,
                "{\"eventId\":\"" + id + "\"}", null));
        return id;
    }

    /** One claim, in its own transaction (rolled back, so the locks go away again). */
    private List<UUID> claim() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> {
            status.setRollbackOnly();
            return repository.lockUnpublishedBatch(100).stream()
                    .filter(m -> m.aggregateId().equals(customerA) || m.aggregateId().equals(customerB))
                    .map(OutboxMessage::id)
                    .toList();
        });
    }

    private int unpublished() {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_event WHERE published_at IS NULL AND aggregate_id IN (?, ?)",
                Integer.class, customerA, customerB);
    }

    private static CompletableFuture<SendResult<String, String>> ack(String key, String payload) {
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, key, payload);
        RecordMetadata metadata = new RecordMetadata(new TopicPartition(TOPIC, 0), 0, 0, 0, 0, 0);
        return CompletableFuture.completedFuture(new SendResult<>(record, metadata));
    }
}
