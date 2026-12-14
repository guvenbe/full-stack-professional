package com.amigoscode.notification.support;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;

import java.time.Instant;
import java.util.UUID;

/** Test data builders. */
public final class TestEvents {

    private TestEvents() {
    }

    public static CustomerEvent event(CustomerEventType type) {
        return new CustomerEvent(UUID.randomUUID(), type, 1L, "Jamila", "jamila@amigoscode.com",
                Instant.parse("2026-12-13T10:15:30Z"));
    }

    /** Raw JSON exactly as the backend's producer sends it (no type headers). */
    public static String json(UUID eventId, CustomerEventType type, long customerId, String name, String email) {
        return """
                {"eventId":"%s","type":"%s","customerId":%d,"name":"%s","email":"%s","occurredAt":"2026-12-13T10:15:30Z"}
                """.formatted(eventId, type, customerId, name, email).strip();
    }
}
