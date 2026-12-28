package com.amigoscode.notification.kafka;

import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.inbox.ProcessedEventRepository;
import com.amigoscode.notification.notification.Notification;
import com.amigoscode.notification.notification.NotificationRepository;
import com.amigoscode.notification.notification.NotificationSender;
import com.amigoscode.notification.support.AbstractIntegrationTest;
import com.amigoscode.notification.support.KafkaTestSupport;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static com.amigoscode.notification.support.TestEvents.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Proves the DB transaction + Kafka retry interplay when the side effect (sending) fails.
 * <p>
 * Uses its own topic: this test class gets a different Spring context (because of the
 * MockitoBean), and the cached context from other test classes is still running a
 * listener on {@code customer.events} in the same consumer group.
 */
@TestPropertySource(properties = "app.kafka.topic.customer-events=customer.events.rollback-test")
class TransactionalRollbackIntegrationTest extends AbstractIntegrationTest {

    private static final String TOPIC = "customer.events.rollback-test";
    private static final String DLT = TOPIC + ".DLT";

    @MockitoBean
    private NotificationSender sender;
    @Autowired
    private NotificationRepository notifications;
    @Autowired
    private ProcessedEventRepository processedEvents;

    @Test
    void failedSendRollsBackThenRetrySucceedsWithExactlyOneRow() throws Exception {
        long customerId = ThreadLocalRandom.current().nextLong(1_000, 1_000_000_000);
        UUID eventId = UUID.randomUUID();

        // 1st attempt: processed_event + notification are INSERTed inside the transaction,
        // then sending blows up -> rollback. 2nd attempt (DefaultErrorHandler retry): success.
        AtomicInteger attempts = new AtomicInteger();
        willAnswer(invocation -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("SMTP server unavailable");
            }
            return null; // 2nd attempt: delivery works
        }).given(sender).send(any(Notification.class));

        KafkaTestSupport.stringTemplate(KAFKA.getBootstrapServers())
                .send(TOPIC, String.valueOf(customerId),
                        json(eventId, CustomerEventType.CUSTOMER_REGISTERED, customerId, "Jamila", "jamila@amigoscode.com"))
                .get();

        await().atMost(Duration.ofSeconds(20)).until(() -> processedEvents.existsById(eventId));

        verify(sender, times(2)).send(any(Notification.class));
        // If the first attempt's INSERTs had been committed, the retry would have been skipped as a
        // duplicate and sender would have been called only once. Exactly one row of each:
        assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId)).hasSize(1);
        assertThat(processedEvents.findById(eventId)).isPresent();
    }

    @Test
    void sendThatKeepsFailingEndsInDeadLetterTopicWithNothingPersisted() throws Exception {
        long customerId = ThreadLocalRandom.current().nextLong(1_000, 1_000_000_000);
        UUID eventId = UUID.randomUUID();
        willThrow(new IllegalStateException("SMTP server unavailable")).given(sender).send(any(Notification.class));
        String key = String.valueOf(customerId);
        String payload = json(eventId, CustomerEventType.CUSTOMER_DELETED, customerId, "Jamila", "jamila@amigoscode.com");

        KafkaTestSupport.stringTemplate(KAFKA.getBootstrapServers()).send(TOPIC, key, payload).get();

        ConsumerRecord<String, byte[]> dead = KafkaTestSupport
                .findRecord(KAFKA.getBootstrapServers(), DLT, key, Duration.ofSeconds(30))
                .orElseThrow(() -> new AssertionError("record not dead-lettered"));

        // max-retries=2 in tests -> 1 attempt + 2 retries
        verify(sender, atLeast(3)).send(any(Notification.class));
        // the event parsed fine, so the DLT gets it back as JSON (not as raw bytes / base64)
        assertThat(new String(dead.value(), StandardCharsets.UTF_8))
                .contains("\"eventId\":\"" + eventId + "\"")
                .contains("\"type\":\"CUSTOMER_DELETED\"");
        assertThat(new String(dead.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_MESSAGE).value()))
                .contains("SMTP server unavailable");
        // every attempt rolled back
        assertThat(processedEvents.existsById(eventId)).isFalse();
        assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId)).isEmpty();
    }
}
