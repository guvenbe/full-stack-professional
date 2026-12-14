package com.amigoscode.notification.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Adapter implementation of {@link NotificationSender}. Simulated delivery: we just log what would have been sent.
 */
@Component
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public void send(Notification notification) {
        log.info("Sending {} notification to {} <{}>: subject='{}' message='{}'",
                notification.getType(),
                notification.getRecipientName(),
                notification.getRecipientEmail(),
                notification.getSubject(),
                notification.getMessage());
    }
}
