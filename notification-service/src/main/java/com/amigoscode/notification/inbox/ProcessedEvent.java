package com.amigoscode.notification.inbox;

import com.amigoscode.notification.event.CustomerEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * Pattern: Idempotent Consumer / Inbox.
 * One row per Kafka event we have successfully processed. event_id is the PRIMARY KEY,
 * so the database itself guarantees an event can only be processed once.
 * <p>
 * Implements {@link Persistable} so that {@code save()} always issues an INSERT for a new
 * object. With an assigned id, Spring Data would otherwise call {@code merge()}, which does
 * a SELECT first and would silently UPDATE an existing row instead of failing on a duplicate.
 */
@Entity
@Table(name = "processed_event")
public class ProcessedEvent implements Persistable<UUID> {

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private CustomerEventType eventType;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    @Transient
    private boolean isNew = true;

    protected ProcessedEvent() {
        // for JPA
        this.isNew = false;
    }

    public ProcessedEvent(UUID eventId, CustomerEventType eventType, Instant processedAt) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.processedAt = processedAt;
    }

    @Override
    public UUID getId() { return eventId; }

    @Override
    public boolean isNew() { return isNew; }

    public CustomerEventType getEventType() { return eventType; }
    public Instant getProcessedAt() { return processedAt; }
}
