package com.amigoscode.notification.notification;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Business metrics of the notification-service, in one place (so names and tags stay
 * consistent, and tests can hand in a {@code SimpleMeterRegistry}).
 * <ul>
 *   <li>{@code notifications.sent{type}}: one per notification actually sent</li>
 *   <li>{@code notifications.duplicates}: redeliveries skipped by the idempotent consumer</li>
 *   <li>{@code notifications.dlt}: records given up on and published to the dead letter topic</li>
 * </ul>
 * Tags must have a small, bounded set of values: {@code type} has 3. Never tag with a
 * customer id or email - every distinct value creates a new time series (cardinality!).
 */
@Component
public class NotificationMetrics {

    private final MeterRegistry registry;
    private final Counter duplicates;
    private final Counter deadLettered;

    public NotificationMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.duplicates = Counter.builder("notifications.duplicates")
                .description("Duplicate events skipped by the idempotent consumer")
                .register(registry);
        this.deadLettered = Counter.builder("notifications.dlt")
                .description("Records published to the dead letter topic")
                .register(registry);
    }

    public void sent(NotificationType type) {
        Counter.builder("notifications.sent")
                .description("Notifications sent, by type")
                .tag("type", type == null ? "UNKNOWN" : type.name())
                .register(registry)   // cached by name+tags: cheap after the first call
                .increment();
    }

    public void duplicate() {
        duplicates.increment();
    }

    public void deadLettered() {
        deadLettered.increment();
    }
}
