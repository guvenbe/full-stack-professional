package com.amigoscode.assistant.activity;

import com.amigoscode.assistant.support.AbstractIntegrationTest;
import com.amigoscode.assistant.support.BackendJwt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Raw JSON on Kafka (exactly what the backend's outbox relay publishes) -> our consumer group ->
 * sentence + embedding in Postgres -> semantic search over REST with a real backend-style JWT.
 */
@AutoConfigureMockMvc
class ActivityIntegrationTest extends AbstractIntegrationTest {

    private static final String TOPIC = "customer.events";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ActivityRepository activity;
    @Autowired
    private JdbcTemplate jdbc;

    private KafkaTemplate<String, String> kafka;

    @BeforeEach
    void setUp() {
        jdbc.update("TRUNCATE activity_event");
        kafka = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class)));
    }

    private static String json(UUID eventId, String type, long customerId, String name, String email, String at) {
        return """
                {"eventId":"%s","type":"%s","customerId":%d,"name":"%s","email":"%s","occurredAt":"%s"}
                """.formatted(eventId, type, customerId, name, email, at).strip();
    }

    private void send(long customerId, String value) throws Exception {
        kafka.send(TOPIC, String.valueOf(customerId), value).get();
    }

    @Test
    void eventsBecomeSearchableByMeaning() throws Exception {
        long id = ThreadLocalRandom.current().nextLong(1_000, 1_000_000);
        send(id, json(UUID.randomUUID(), "CUSTOMER_REGISTERED", id, "Jamila", "jamila@amigoscode.com", "2026-12-01T09:00:00Z"));
        send(id + 1, json(UUID.randomUUID(), "CUSTOMER_UPDATED", id + 1, "Bo", "bo@amigoscode.com", "2026-12-02T09:00:00Z"));
        send(id + 2, json(UUID.randomUUID(), "CUSTOMER_DELETED", id + 2, "Ali", "ali@amigoscode.com", "2026-12-03T09:00:00Z"));

        await().atMost(Duration.ofSeconds(30)).until(() -> activity.count() == 3);

        String token = BackendJwt.issueToken("jamila@amigoscode.com", List.of("ROLE_USER"));
        var result = mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", "who left recently?")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("CUSTOMER_DELETED"))
                .andExpect(jsonPath("$[0].customerId").value(id + 2))
                .andReturn();
        System.out.println("who left recently? -> " + result.getResponse().getContentAsString());

        mockMvc.perform(get("/api/v1/assistant/activity/search").param("q", "new sign ups")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("CUSTOMER_REGISTERED"));
    }

    @Test
    void redeliveredEventIsStoredOnce() throws Exception {
        long id = ThreadLocalRandom.current().nextLong(1_000_000, 2_000_000);
        UUID eventId = UUID.randomUUID();
        String event = json(eventId, "CUSTOMER_UPDATED", id, "Bo", "bo@amigoscode.com", "2026-12-02T09:00:00Z");
        UUID marker = UUID.randomUUID();

        send(id, event);
        send(id, event); // at-least-once: the same event twice
        // same key -> same partition -> processed in order: once the marker is in, both copies were handled
        send(id, json(marker, "CUSTOMER_DELETED", id, "Bo", "bo@amigoscode.com", "2026-12-03T09:00:00Z"));

        await().atMost(Duration.ofSeconds(30)).until(() -> activity.exists(marker));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_event WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(1);
    }

    @Test
    void poisonPillIsSkippedAndTheConsumerKeepsGoing() throws Exception {
        long id = ThreadLocalRandom.current().nextLong(2_000_000, 3_000_000);
        UUID after = UUID.randomUUID();

        send(id, "not json");
        send(id, "{\"eventId\":null,\"type\":\"CUSTOMER_DELETED\"}"); // incomplete: rejected by the record
        send(id, json(after, "CUSTOMER_REGISTERED", id, "Cy", "cy@amigoscode.com", "2026-12-04T09:00:00Z"));

        await().atMost(Duration.ofSeconds(30)).until(() -> activity.exists(after));
    }
}
