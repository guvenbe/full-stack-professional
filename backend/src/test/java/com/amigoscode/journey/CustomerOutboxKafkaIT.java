package com.amigoscode.journey;

import com.amigoscode.AbstractIntegrationTest;
import com.amigoscode.customer.CustomerRegistrationRequest;
import com.amigoscode.customer.CustomerUpdateRequest;
import com.amigoscode.testsupport.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;

/**
 * End-to-end proof of the Transactional Outbox:
 * HTTP request → customer row + outbox row (one transaction) → OutboxRelay
 * (scheduled) → Kafka topic → our test consumer.
 */
class CustomerOutboxKafkaIT extends AbstractIntegrationTest {

    private static final String CUSTOMER_PATH = "/api/v1/customers";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${app.kafka.topic.customer-events}")
    private String topic;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private KafkaTestConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new KafkaTestConsumer(KAFKA.getBootstrapServers(), topic);
    }

    @AfterEach
    void tearDown() {
        consumer.close();
    }

    @Test
    void registerUpdateDeleteArePublishedToKafkaViaTheOutbox() {
        // Given / When: register
        CustomerRegistrationRequest request = CustomerIT.randomRegistrationRequest();
        String jwt = restTestClient.post()
                .uri(CUSTOMER_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange()
                .expectStatus().isOk()
                .returnResult()
                .getResponseHeaders()
                .getFirst(AUTHORIZATION);

        Integer customerId = jdbcTemplate.queryForObject(
                "SELECT id FROM customer WHERE email = ?", Integer.class, request.email());
        String key = String.valueOf(customerId);

        // Then: the outbox row was committed together with the customer...
        Map<String, Object> outboxRow = jdbcTemplate.queryForMap(
                "SELECT aggregate_type, event_type FROM outbox_event WHERE aggregate_id = ?", key);
        assertThat(outboxRow)
                .containsEntry("aggregate_type", "Customer")
                .containsEntry("event_type", "CUSTOMER_REGISTERED");

        // ...and the relay publishes it to Kafka, keyed by customerId
        ConsumerRecord<String, String> registered = awaitRecords(key, 1).getFirst();
        assertContract(registered, "CUSTOMER_REGISTERED", customerId, request.name(), request.email());

        // ...and marks the row as published
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM outbox_event WHERE aggregate_id = ? AND published_at IS NULL",
                        Integer.class, key)).isZero());

        // When: update, then delete
        restTestClient.put()
                .uri(CUSTOMER_PATH + "/{id}", customerId)
                .header(AUTHORIZATION, "Bearer " + jwt)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CustomerUpdateRequest("Renamed Person", null, null))
                .exchange()
                .expectStatus().isOk();
        restTestClient.delete()
                .uri(CUSTOMER_PATH + "/{id}", customerId)
                .header(AUTHORIZATION, "Bearer " + jwt)
                .exchange()
                .expectStatus().isOk();

        // Then: same key → same partition → events arrive in order
        List<ConsumerRecord<String, String>> records = awaitRecords(key, 3);
        assertContract(records.get(1), "CUSTOMER_UPDATED", customerId, "Renamed Person", request.email());
        assertContract(records.get(2), "CUSTOMER_DELETED", customerId, "Renamed Person", request.email());
        assertThat(records).extracting(ConsumerRecord::partition).containsOnly(registered.partition());
    }

    private List<ConsumerRecord<String, String>> awaitRecords(String key, int count) {
        return await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(200))
                .until(() -> consumer.recordsWithKey(key), records -> records.size() >= count);
    }

    /** The exact wire contract the notification-service relies on. */
    private void assertContract(ConsumerRecord<String, String> record,
                                String type, Integer customerId, String name, String email) {
        // no Spring type headers (__TypeId__ etc.): plain JSON only. The one header allowed is
        // the W3C traceparent written by the KafkaTemplate observation (Chapter 16).
        assertThat(record.headers().toArray())
                .extracting(org.apache.kafka.common.header.Header::key)
                .allMatch("traceparent"::equals);

        JsonNode json = jsonMapper.readTree(record.value());
        assertThat(json.propertyNames())
                .containsExactlyInAnyOrder("eventId", "type", "customerId", "name", "email", "occurredAt");
        assertThat(UUID.fromString(json.get("eventId").asString())).isNotNull();
        assertThat(json.get("type").asString()).isEqualTo(type);
        assertThat(json.get("customerId").isInt()).isTrue();
        assertThat(json.get("customerId").asInt()).isEqualTo(customerId);
        assertThat(json.get("name").asString()).isEqualTo(name);
        assertThat(json.get("email").asString()).isEqualTo(email);
        // ISO-8601 string, not epoch number
        assertThat(json.get("occurredAt").isString()).isTrue();
        assertThat(Instant.parse(json.get("occurredAt").asString()))
                .isBefore(Instant.now().plusSeconds(1));
    }
}
