package com.amigoscode.outbox;

import java.util.UUID;

/**
 * A row of the {@code outbox_event} table that still has to be relayed.
 *
 * @param traceParent W3C {@code traceparent} of the trace that wrote the row (nullable),
 *                    see {@link OutboxTracing}
 * @param attempts    how many sends of this row have failed so far (drives the retry backoff)
 */
public record OutboxMessage(
        UUID id,
        String aggregateType,
        String aggregateId,
        String eventType,
        String payload,
        String traceParent,
        int attempts
) {

    /** A brand-new event, as the write side creates it: nothing has been tried yet. */
    public OutboxMessage(UUID id, String aggregateType, String aggregateId,
                         String eventType, String payload, String traceParent) {
        this(id, aggregateType, aggregateId, eventType, payload, traceParent, 0);
    }
}
