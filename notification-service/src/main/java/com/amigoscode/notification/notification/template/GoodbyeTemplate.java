package com.amigoscode.notification.notification.template;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.NotificationType;
import org.springframework.stereotype.Component;

import static com.amigoscode.notification.notification.template.NotificationTemplate.displayName;

@Component
public class GoodbyeTemplate implements NotificationTemplate {

    @Override
    public CustomerEventType eventType() { return CustomerEventType.CUSTOMER_DELETED; }

    @Override
    public NotificationType notificationType() { return NotificationType.GOODBYE; }

    @Override
    public String subject(CustomerEvent event) {
        return "Goodbye from Amigoscode";
    }

    @Override
    public String message(CustomerEvent event) {
        return "Hi %s, your Amigoscode account has been deleted. We're sorry to see you go!"
                .formatted(displayName(event));
    }
}
