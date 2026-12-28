package com.amigoscode.notification.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "notification",
        uniqueConstraints = @UniqueConstraint(
                name = "notification_event_id_unique",
                columnNames = "event_id"
        )
)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "recipient_email", nullable = false)
    private String recipientEmail;

    @Column(name = "recipient_name")
    private String recipientName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationType type;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false)
    private String message;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;

    protected Notification() {
        // for JPA
    }

    public Notification(UUID eventId,
                        Long customerId,
                        String recipientEmail,
                        String recipientName,
                        NotificationType type,
                        String subject,
                        String message,
                        Instant sentAt) {
        this.eventId = eventId;
        this.customerId = customerId;
        this.recipientEmail = recipientEmail;
        this.recipientName = recipientName;
        this.type = type;
        this.subject = subject;
        this.message = message;
        this.sentAt = sentAt;
    }

    public Long getId() { return id; }
    public UUID getEventId() { return eventId; }
    public Long getCustomerId() { return customerId; }
    public String getRecipientEmail() { return recipientEmail; }
    public String getRecipientName() { return recipientName; }
    public NotificationType getType() { return type; }
    public String getSubject() { return subject; }
    public String getMessage() { return message; }
    public Instant getSentAt() { return sentAt; }

    @Override
    public String toString() {
        return "Notification{id=%d, eventId=%s, customerId=%d, type=%s, to=%s}"
                .formatted(id, eventId, customerId, type, recipientEmail);
    }
}
