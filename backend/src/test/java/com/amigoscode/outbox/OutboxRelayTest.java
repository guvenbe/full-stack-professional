package com.amigoscode.outbox;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.tck.TestObservationRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static io.micrometer.observation.tck.TestObservationRegistryAssert.assertThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Pure unit test of the relay loop: Kafka and the database are mocked. */
@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

    private static final String TOPIC = "customer.events";

    @Mock
    private OutboxRepository outboxRepository;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;
    @Mock
    private PlatformTransactionManager transactionManager;

    private OutboxRelay underTest;

    // real in-memory registries instead of mocks: assert on what was recorded
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final TestObservationRegistry observationRegistry = TestObservationRegistry.create();

    private final OutboxMessage first = message("1");
    private final OutboxMessage second = message("2");

    @BeforeEach
    void setUp() {
        // TransactionTemplate works with any PlatformTransactionManager, even a mock
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        underTest = new OutboxRelay(outboxRepository, kafkaTemplate, transactionManager,
                new OutboxProperties(100, Duration.ofSeconds(1), Duration.ofDays(7),
                        new OutboxProperties.Relay(true, Duration.ofMillis(500), Duration.ofSeconds(60))), TOPIC,
                meterRegistry, observationRegistry);
    }

    @Test
    void sendsEachRowKeyedByAggregateIdAndMarksItPublished() {
        when(outboxRepository.lockUnpublishedBatch(100)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(TOPIC, "1", first.payload())).thenReturn(ack(first));
        when(kafkaTemplate.send(TOPIC, "2", second.payload())).thenReturn(ack(second));

        underTest.relay();

        InOrder inOrder = inOrder(kafkaTemplate, outboxRepository, transactionManager);
        inOrder.verify(kafkaTemplate).send(TOPIC, "1", first.payload());
        inOrder.verify(outboxRepository).markPublished(first.id());
        inOrder.verify(kafkaTemplate).send(TOPIC, "2", second.payload());
        inOrder.verify(outboxRepository).markPublished(second.id());
        inOrder.verify(transactionManager).commit(any());

        assertThat(meterRegistry.get("outbox.published").tag("event.type", "CUSTOMER_UPDATED")
                .counter().count()).isEqualTo(2.0);
        assertThat(observationRegistry)
                .hasNumberOfObservationsWithNameEqualTo("outbox.relay", 2)
                .hasObservationWithNameEqualTo("outbox.relay")
                .that()
                .hasContextualNameEqualTo("outbox relay CUSTOMER_UPDATED")
                .hasLowCardinalityKeyValue("event.type", "CUSTOMER_UPDATED")
                .hasBeenStopped();
    }

    @Test
    void failedSendSchedulesARetryWithBackoffAndStopsTheBatch() {
        when(outboxRepository.lockUnpublishedBatch(100)).thenReturn(List.of(first, second));
        when(kafkaTemplate.send(TOPIC, "1", first.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        underTest.relay();

        // first failure: 0.5s base, "equal jitter" makes it 250..500ms
        ArgumentCaptor<Duration> delay = ArgumentCaptor.forClass(Duration.class);
        verify(outboxRepository).scheduleRetry(eq(first.id()), delay.capture());
        assertThat(delay.getValue()).isBetween(Duration.ofMillis(250), Duration.ofMillis(500));
        verify(outboxRepository, never()).markPublished(any());
        // the second row is left for the next run
        verify(kafkaTemplate, never()).send(TOPIC, "2", second.payload());

        assertThat(meterRegistry.get("outbox.publish.failures").counter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.find("outbox.published").counter()).isNull();
    }

    /**
     * The bug Chapter 16 found: after 10 failed sends the old relay parked the row for good.
     * Here Kafka is "down" for 15 runs in a row (think: a few minutes), then comes back.
     * The repository is mocked, so we feed the relay the row with its growing attempts count,
     * just like the real claim query would after each backoff has run out.
     */
    @Test
    void longOutageNeverParksTheRowAndBackoffIsCapped() {
        int outageRuns = 15;   // more than the old max-attempts of 10
        when(kafkaTemplate.send(TOPIC, "1", first.payload()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        ArgumentCaptor<Duration> delays = ArgumentCaptor.forClass(Duration.class);
        for (int failedSoFar = 0; failedSoFar < outageRuns; failedSoFar++) {
            when(outboxRepository.lockUnpublishedBatch(100)).thenReturn(List.of(withAttempts(first, failedSoFar)));
            underTest.relay();
        }
        verify(outboxRepository, times(outageRuns)).scheduleRetry(eq(first.id()), delays.capture());

        // Kafka is back
        when(kafkaTemplate.send(TOPIC, "1", first.payload())).thenReturn(ack(first));
        when(outboxRepository.lockUnpublishedBatch(100)).thenReturn(List.of(withAttempts(first, outageRuns)));
        underTest.relay();

        verify(outboxRepository).markPublished(first.id());
        assertThat(meterRegistry.get("outbox.publish.failures").counter().count()).isEqualTo(outageRuns);
        assertThat(meterRegistry.get("outbox.published").counter().count()).isEqualTo(1.0);
        // the waits grew (failure 1 waits at most 0.5s, failure 8 at least 30s)...
        assertThat(delays.getAllValues().getFirst()).isLessThanOrEqualTo(Duration.ofMillis(500));
        assertThat(delays.getAllValues().get(7)).isGreaterThanOrEqualTo(Duration.ofSeconds(30));
        // ...but never past max-backoff, so recovery is noticed within a minute
        assertThat(delays.getAllValues()).allSatisfy(d -> assertThat(d).isLessThanOrEqualTo(Duration.ofSeconds(60)));
    }

    @Test
    void nothingToDoWhenOutboxIsEmpty() {
        when(outboxRepository.lockUnpublishedBatch(100)).thenReturn(List.of());

        underTest.relay();

        verifyNoInteractions(kafkaTemplate);
    }

    private static OutboxMessage message(String customerId) {
        return new OutboxMessage(UUID.randomUUID(), "Customer", customerId, "CUSTOMER_UPDATED",
                "{\"customerId\":" + customerId + "}",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    }

    private static OutboxMessage withAttempts(OutboxMessage m, int attempts) {
        return new OutboxMessage(m.id(), m.aggregateType(), m.aggregateId(), m.eventType(),
                m.payload(), m.traceParent(), attempts);
    }

    private static CompletableFuture<SendResult<String, String>> ack(OutboxMessage m) {
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, m.aggregateId(), m.payload());
        RecordMetadata metadata = new RecordMetadata(new TopicPartition(TOPIC, 0), 0, 0, 0, 0, 0);
        return CompletableFuture.completedFuture(new SendResult<>(record, metadata));
    }
}
