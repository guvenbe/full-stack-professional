package com.amigoscode.notification.notification;

import java.time.Instant;
import java.util.UUID;

/**
 * Pattern: DTO. API representation - never expose JPA entities directly.
 */
public record NotificationResponse(
        Long id,
        UUID eventId,
        Long customerId,
        String recipientEmail,
        String recipientName,
        NotificationType type,
        String subject,
        String message,
        Instant sentAt
) {
    static NotificationResponse from(Notification n) {
        return new NotificationResponse(
                n.getId(), n.getEventId(), n.getCustomerId(),
                n.getRecipientEmail(), n.getRecipientName(), n.getType(),
                n.getSubject(), n.getMessage(), n.getSentAt());
    }
}
