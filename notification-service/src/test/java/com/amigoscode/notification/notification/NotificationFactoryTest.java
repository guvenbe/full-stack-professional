package com.amigoscode.notification.notification;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.notification.template.GoodbyeTemplate;
import com.amigoscode.notification.notification.template.ProfileUpdatedTemplate;
import com.amigoscode.notification.notification.template.WelcomeTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.amigoscode.notification.support.TestEvents.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationFactoryTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final NotificationFactory underTest = new NotificationFactory(
            List.of(new WelcomeTemplate(), new ProfileUpdatedTemplate(), new GoodbyeTemplate()), clock);

    @Test
    void registeredEventBecomesWelcomeNotification() {
        CustomerEvent event = event(CustomerEventType.CUSTOMER_REGISTERED);

        Notification notification = underTest.create(event);

        assertThat(notification.getType()).isEqualTo(NotificationType.WELCOME);
        assertThat(notification.getSubject()).isEqualTo("Welcome to Amigoscode, Jamila!");
        assertThat(notification.getMessage()).startsWith("Hi Jamila, thanks for registering");
        assertThat(notification.getEventId()).isEqualTo(event.eventId());
        assertThat(notification.getCustomerId()).isEqualTo(1L);
        assertThat(notification.getRecipientEmail()).isEqualTo("jamila@amigoscode.com");
        assertThat(notification.getRecipientName()).isEqualTo("Jamila");
        assertThat(notification.getSentAt()).isEqualTo(NOW);
        assertThat(notification.getId()).isNull(); // not persisted yet
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "CUSTOMER_REGISTERED, WELCOME,         Welcome to Amigoscode",
            "CUSTOMER_UPDATED,    PROFILE_UPDATED, Your profile was updated",
            "CUSTOMER_DELETED,    GOODBYE,         Goodbye from Amigoscode"
    })
    void everyEventTypeHasItsOwnNotification(CustomerEventType eventType,
                                             NotificationType expectedType,
                                             String expectedSubjectPrefix) {
        Notification notification = underTest.create(event(eventType));

        assertThat(notification.getType()).isEqualTo(expectedType);
        assertThat(notification.getSubject()).startsWith(expectedSubjectPrefix);
        assertThat(notification.getMessage()).contains("Jamila");
    }

    @Test
    void blankNameFallsBackToGenericGreeting() {
        var event = new CustomerEvent(UUID.randomUUID(), CustomerEventType.CUSTOMER_DELETED,
                7L, " ", "anon@amigoscode.com", NOW);

        Notification notification = underTest.create(event);

        assertThat(notification.getMessage()).startsWith("Hi there,");
    }

    @Test
    void failsFastWhenAnEventTypeHasNoTemplate() {
        assertThatThrownBy(() -> new NotificationFactory(List.of(new WelcomeTemplate()), clock))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CUSTOMER_UPDATED")
                .hasMessageContaining("CUSTOMER_DELETED");
    }

    @Test
    void failsFastWhenTwoTemplatesClaimTheSameEventType() {
        assertThatThrownBy(() -> new NotificationFactory(
                List.of(new WelcomeTemplate(), new WelcomeTemplate()), clock))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Two templates");
    }
}
