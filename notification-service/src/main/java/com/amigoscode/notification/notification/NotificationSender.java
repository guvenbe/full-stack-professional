package com.amigoscode.notification.notification;

/**
 * Pattern: Strategy / Adapter (port). Abstraction over "actually delivering" a notification (email, SMS, push...).
 * Swap the implementation without touching the Kafka or persistence code.
 */
public interface NotificationSender {

    void send(Notification notification);
}
