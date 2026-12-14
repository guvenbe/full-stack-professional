package com.amigoscode.assistant.activity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Our own copy of the event contract (no shared library between services: each consumer owns
 * its view of the message). Same shape as the backend publishes:
 * <pre>
 * {"eventId":"5f0c...","type":"CUSTOMER_DELETED","customerId":1,
 *  "name":"Jamila","email":"jamila@amigoscode.com","occurredAt":"2026-12-13T10:15:30Z"}
 * </pre>
 */
public record CustomerEvent(UUID eventId, CustomerEventType type, Long customerId, String name,
                            String email, Instant occurredAt) {
    public CustomerEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
    }
}
