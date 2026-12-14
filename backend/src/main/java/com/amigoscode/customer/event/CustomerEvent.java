package com.amigoscode.customer.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Integration event published to the {@code customer.events} Kafka topic.
 * <p>
 * THIS IS A PUBLIC CONTRACT (the notification-service consumes it): record key =
 * customerId as String, value = this record as plain JSON, occurredAt as an
 * ISO-8601 string. Do not rename or remove fields.
 */
public record CustomerEvent(
        UUID eventId,
        CustomerEventType type,
        Integer customerId,
        String name,
        String email,
        Instant occurredAt
) {
    /** Static factory: fills in a fresh eventId and the current instant. */
    public static CustomerEvent of(CustomerEventType type, Integer customerId, String name, String email) {
        return new CustomerEvent(UUID.randomUUID(), type, customerId, name, email, Instant.now());
    }
}
