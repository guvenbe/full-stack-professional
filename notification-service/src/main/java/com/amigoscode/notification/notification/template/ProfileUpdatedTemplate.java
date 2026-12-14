package com.amigoscode.notification.notification.template;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.NotificationType;
import org.springframework.stereotype.Component;

import static com.amigoscode.notification.notification.template.NotificationTemplate.displayName;

@Component
public class ProfileUpdatedTemplate implements NotificationTemplate {

    @Override
    public CustomerEventType eventType() { return CustomerEventType.CUSTOMER_UPDATED; }

    @Override
    public NotificationType notificationType() { return NotificationType.PROFILE_UPDATED; }

    @Override
    public String subject(CustomerEvent event) {
        return "Your profile was updated";
    }

    @Override
    public String message(CustomerEvent event) {
        return ("Hi %s, the details of your Amigoscode profile were just updated. "
                + "If this wasn't you, please contact support.").formatted(displayName(event));
    }
}
