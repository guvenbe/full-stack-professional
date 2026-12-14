package com.amigoscode.notification.notification;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.template.NotificationTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Pattern: Factory (creates {@link Notification}s from events) backed by a
 * Strategy registry: {@code Map<CustomerEventType, NotificationTemplate>}.
 * Spring injects every {@link NotificationTemplate} bean; we index them by event type
 * and fail fast at startup if an event type has no template (or two).
 */
@Component
public class NotificationFactory {

    private final Map<CustomerEventType, NotificationTemplate> templates;
    private final Clock clock;

    public NotificationFactory(List<NotificationTemplate> templates, Clock clock) {
        this.clock = clock;
        this.templates = new EnumMap<>(CustomerEventType.class);
        for (NotificationTemplate template : templates) {
            NotificationTemplate previous = this.templates.put(template.eventType(), template);
            if (previous != null) {
                throw new IllegalStateException("Two templates registered for " + template.eventType());
            }
        }
        List<CustomerEventType> missing = Arrays.stream(CustomerEventType.values())
                .filter(type -> !this.templates.containsKey(type))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No NotificationTemplate for event types " + missing);
        }
    }

    public Notification create(CustomerEvent event) {
        NotificationTemplate template = templates.get(event.type());
        return new Notification(
                event.eventId(),
                event.customerId(),
                event.email(),
                event.name(),
                template.notificationType(),
                template.subject(event),
                template.message(event),
                Instant.now(clock)
        );
    }
}
