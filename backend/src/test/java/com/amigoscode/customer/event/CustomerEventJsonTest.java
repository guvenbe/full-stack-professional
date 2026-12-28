package com.amigoscode.customer.event;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.boot.test.json.JacksonTester;
import org.springframework.boot.test.json.JsonContent;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract test for the Kafka payload. {@code @JsonTest} boots only Jackson with
 * Boot's configuration: the very JsonMapper that CustomerEventOutbox uses to
 * write the outbox payload. If someone renames a field or changes the date
 * format, this test breaks before the notification-service does.
 */
@JsonTest
class CustomerEventJsonTest {

    @Autowired
    private JacksonTester<CustomerEvent> json;

    private static final CustomerEvent EVENT = new CustomerEvent(
            UUID.fromString("3f1c1a3e-9d7b-4d6c-9a43-5d2b8d2f6b11"),
            CustomerEventType.CUSTOMER_REGISTERED,
            42,
            "Jamila Ahmed",
            "jamila@amigoscode.com",
            Instant.parse("2026-01-15T10:15:30Z"));

    @Test
    void serializesToTheAgreedContract() throws Exception {
        JsonContent<CustomerEvent> content = json.write(EVENT);

        // strict comparison: no extra fields allowed, ISO-8601 instant, enum as name
        assertThat(content).isStrictlyEqualToJson("""
                {
                  "eventId": "3f1c1a3e-9d7b-4d6c-9a43-5d2b8d2f6b11",
                  "type": "CUSTOMER_REGISTERED",
                  "customerId": 42,
                  "name": "Jamila Ahmed",
                  "email": "jamila@amigoscode.com",
                  "occurredAt": "2026-01-15T10:15:30Z"
                }
                """);
        assertThat(content).extractingJsonPathStringValue("$.occurredAt")
                .isEqualTo("2026-01-15T10:15:30Z");
    }

    @Test
    void deserializesWhatTheConsumerWillSee() throws Exception {
        String payload = """
                {"eventId":"3f1c1a3e-9d7b-4d6c-9a43-5d2b8d2f6b11","type":"CUSTOMER_REGISTERED",
                 "customerId":42,"name":"Jamila Ahmed","email":"jamila@amigoscode.com",
                 "occurredAt":"2026-01-15T10:15:30Z"}
                """;

        assertThat(json.parseObject(payload)).isEqualTo(EVENT);
    }
}
