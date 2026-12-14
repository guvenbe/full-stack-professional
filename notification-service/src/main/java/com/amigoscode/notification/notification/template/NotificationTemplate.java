package com.amigoscode.notification.notification.template;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.NotificationType;

/**
 * Pattern: Strategy. One implementation per event type knows how to word its message.
 * The {@code NotificationFactory} keeps a registry (EnumMap) of these strategies.
 * Adding a new kind of notification = adding one new @Component, no if/else to edit.
 */
public interface NotificationTemplate {

    /** The event type this template handles. */
    CustomerEventType eventType();

    NotificationType notificationType();

    String subject(CustomerEvent event);

    String message(CustomerEvent event);

    static String displayName(CustomerEvent event) {
        return event.name() == null || event.name().isBlank() ? "there" : event.name();
    }
}
