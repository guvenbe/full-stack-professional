package com.amigoscode.notification.kafka;

import com.amigoscode.notification.inbox.ProcessedEventRepository;
import com.amigoscode.notification.notification.Notification;
import com.amigoscode.notification.notification.NotificationRepository;
import com.amigoscode.notification.notification.NotificationType;
import com.amigoscode.notification.support.AbstractIntegrationTest;
import com.amigoscode.notification.support.BackendJwt;
import com.amigoscode.notification.support.KafkaTestSupport;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.amigoscode.notification.event.CustomerEventType.CUSTOMER_DELETED;
import static com.amigoscode.notification.event.CustomerEventType.CUSTOMER_REGISTERED;
import static com.amigoscode.notification.event.CustomerEventType.CUSTOMER_UPDATED;
import static com.amigoscode.notification.support.TestEvents.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end through real infrastructure: raw JSON on Kafka -> listener -> Postgres -> REST.
 * Each test uses its own random customerId so tests don't see each other's rows.
 */
@AutoConfigureMockMvc
class CustomerEventIntegrationTest extends AbstractIntegrationTest {

    private static final String TOPIC = "customer.events";
    private static final String DLT = "customer.events.DLT";

    @Autowired
    private NotificationRepository notifications;
    @Autowired
    private ProcessedEventRepository processedEvents;
    @Autowired
    private MockMvc mockMvc;

    private KafkaTemplate<String, String> kafka;
    private long customerId;

    @BeforeEach
    void setUp() {
        kafka = KafkaTestSupport.stringTemplate(KAFKA.getBootstrapServers());
        customerId = ThreadLocalRandom.current().nextLong(1_000, 1_000_000_000);
    }

    private void send(String key, String value) throws Exception {
        kafka.send(TOPIC, key, value).get(); // .get(): make sure it really reached the broker
    }

    @Test
    void registrationEventCreatesWelcomeNotificationVisibleOverRest() throws Exception {
        UUID eventId = UUID.randomUUID();

        send(String.valueOf(customerId),
                json(eventId, CUSTOMER_REGISTERED, customerId, "Jamila", "jamila@amigoscode.com"));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId))
                        .singleElement()
                        .satisfies(n -> {
                            assertThat(n.getEventId()).isEqualTo(eventId);
                            assertThat(n.getType()).isEqualTo(NotificationType.WELCOME);
                            assertThat(n.getSubject()).isEqualTo("Welcome to Amigoscode, Jamila!");
                            assertThat(n.getRecipientEmail()).isEqualTo("jamila@amigoscode.com");
                        }));
        assertThat(processedEvents.existsById(eventId)).isTrue();

        // ...and the frontend can read it with a token issued by the backend
        String token = BackendJwt.issueToken("jamila@amigoscode.com", List.of("ROLE_USER"));
        mockMvc.perform(get("/api/v1/notifications/customers/{id}", customerId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(eventId.toString()))
                .andExpect(jsonPath("$[0].type").value("WELCOME"));
    }

    @Test
    void fullLifecycleProducesThreeNotificationsNewestFirst() throws Exception {
        String key = String.valueOf(customerId); // same key -> same partition -> order preserved
        send(key, json(UUID.randomUUID(), CUSTOMER_REGISTERED, customerId, "Ali", "ali@amigoscode.com"));
        send(key, json(UUID.randomUUID(), CUSTOMER_UPDATED, customerId, "Ali B", "ali@amigoscode.com"));
        send(key, json(UUID.randomUUID(), CUSTOMER_DELETED, customerId, "Ali B", "ali@amigoscode.com"));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId))
                        .extracting(Notification::getType)
                        .containsExactly(NotificationType.GOODBYE, NotificationType.PROFILE_UPDATED,
                                NotificationType.WELCOME));
    }

    @Test
    void duplicateEventIsProcessedOnlyOnce() throws Exception {
        UUID eventId = UUID.randomUUID();
        String payload = json(eventId, CUSTOMER_UPDATED, customerId, "Jamila", "jamila@amigoscode.com");

        // at-least-once delivery: the outbox relay may publish the same event twice
        send(String.valueOf(customerId), payload);
        send(String.valueOf(customerId), payload);
        // a marker event AFTER the duplicates on the same partition: once it is processed,
        // we know both copies of the duplicate have been consumed too
        UUID markerId = UUID.randomUUID();
        send(String.valueOf(customerId), json(markerId, CUSTOMER_DELETED, customerId, "Jamila", "jamila@amigoscode.com"));

        await().atMost(Duration.ofSeconds(20)).until(() -> processedEvents.existsById(markerId));

        assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId))
                .extracting(Notification::getEventId)
                .containsExactlyInAnyOrder(eventId, markerId); // one row per eventId, not three
    }

    @Test
    void poisonPillGoesToDeadLetterTopicAndDoesNotBlockThePartition() throws Exception {
        String key = String.valueOf(customerId);
        String poisonPill = "{this is not json";

        send(key, poisonPill);
        // a valid event behind the poison pill on the same partition must still be processed
        UUID nextEventId = UUID.randomUUID();
        send(key, json(nextEventId, CUSTOMER_REGISTERED, customerId, "Next", "next@amigoscode.com"));

        ConsumerRecord<String, byte[]> dead = KafkaTestSupport
                .findRecord(KAFKA.getBootstrapServers(), DLT, key, Duration.ofSeconds(20))
                .orElseThrow(() -> new AssertionError("poison pill not found on " + DLT));

        assertThat(new String(dead.value(), StandardCharsets.UTF_8)).isEqualTo(poisonPill); // original bytes
        assertThat(new String(dead.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value()))
                .isEqualTo(TOPIC);
        assertThat(new String(dead.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_FQCN).value()))
                .contains("DeserializationException");

        await().atMost(Duration.ofSeconds(20)).until(() -> processedEvents.existsById(nextEventId));
    }

    @Test
    void eventMissingRequiredFieldsIsDeadLettered() throws Exception {
        String key = String.valueOf(customerId);
        // valid JSON, but no eventId -> the record's compact constructor rejects it
        String invalid = """
                {"type":"CUSTOMER_REGISTERED","customerId":%d,"name":"X","email":"x@amigoscode.com"}
                """.formatted(customerId).strip();

        send(key, invalid);

        assertThat(KafkaTestSupport.findRecord(KAFKA.getBootstrapServers(), DLT, key, Duration.ofSeconds(20)))
                .isPresent();
        assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(customerId)).isEmpty();
    }
}
