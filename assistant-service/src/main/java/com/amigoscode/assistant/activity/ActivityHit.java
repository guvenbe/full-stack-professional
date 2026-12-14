package com.amigoscode.assistant.activity;

import java.time.Instant;
import java.util.UUID;

/** @param distance cosine distance to the query (smaller = closer in meaning) */
public record ActivityHit(UUID eventId, long customerId, String type, String text, Instant occurredAt,
                          double distance) {
}
