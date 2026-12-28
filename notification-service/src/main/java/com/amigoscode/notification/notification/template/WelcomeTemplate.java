package com.amigoscode.notification.notification.template;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.NotificationType;
import org.springframework.stereotype.Component;

import static com.amigoscode.notification.notification.template.NotificationTemplate.displayName;

@Component
public class WelcomeTemplate implements NotificationTemplate {

    @Override
    public CustomerEventType eventType() { return CustomerEventType.CUSTOMER_REGISTERED; }

    @Override
    public NotificationType notificationType() { return NotificationType.WELCOME; }

    @Override
    public String subject(CustomerEvent event) {
        return "Welcome to Amigoscode, %s!".formatted(displayName(event));
    }

    @Override
    public String message(CustomerEvent event) {
        return "Hi %s, thanks for registering with Amigoscode. Your account is ready to use."
                .formatted(displayName(event));
    }
}
