package com.amigoscode.notification.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Our own copy of the event contract (no shared library between services).
 * <pre>
 * {"eventId":"5f0c...","type":"CUSTOMER_REGISTERED","customerId":1,
 *  "name":"Jamila","email":"jamila@amigoscode.com","occurredAt":"2026-12-13T10:15:30Z"}
 * </pre>
 * The compact constructor rejects incomplete events. Jackson calls this constructor while
 * deserializing, so an incomplete event fails inside the ErrorHandlingDeserializer and is
 * treated exactly like unparseable JSON: it goes straight to the dead letter topic.
 */
public record CustomerEvent(
        UUID eventId,
        CustomerEventType type,
        Long customerId,
        String name,
        String email,
        Instant occurredAt
) {
    public CustomerEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(email, "email must not be null");
    }
}
