package com.amigoscode.notification.notification;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.inbox.ProcessedEvent;
import com.amigoscode.notification.inbox.ProcessedEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.amigoscode.notification.support.TestEvents.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");

    @Mock
    private ProcessedEventRepository processedEvents;
    @Mock
    private NotificationRepository notifications;
    @Mock
    private NotificationFactory factory;
    @Mock
    private NotificationSender sender;

    private NotificationService underTest;

    // a real, in-memory registry: we assert on the meters instead of mocking Micrometer
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        underTest = new NotificationService(processedEvents, notifications, factory, sender,
                Clock.fixed(NOW, ZoneOffset.UTC), new NotificationMetrics(meterRegistry));
    }

    @Test
    void newEventIsRecordedStoredAndSent() {
        CustomerEvent event = event(CustomerEventType.CUSTOMER_REGISTERED);
        Notification notification = mock(Notification.class);
        given(processedEvents.existsById(event.eventId())).willReturn(false);
        given(factory.create(event)).willReturn(notification);
        given(notifications.save(notification)).willReturn(notification);

        Optional<Notification> result = underTest.handle(event);

        assertThat(result).containsSame(notification);
        // inbox row first, then the notification, and only then the side effect
        InOrder inOrder = inOrder(processedEvents, notifications, sender);
        ArgumentCaptor<ProcessedEvent> inbox = ArgumentCaptor.forClass(ProcessedEvent.class);
        inOrder.verify(processedEvents).saveAndFlush(inbox.capture());
        inOrder.verify(notifications).save(notification);
        inOrder.verify(sender).send(notification);

        assertThat(inbox.getValue().getId()).isEqualTo(event.eventId());
        assertThat(inbox.getValue().getEventType()).isEqualTo(CustomerEventType.CUSTOMER_REGISTERED);
        assertThat(inbox.getValue().getProcessedAt()).isEqualTo(NOW);
        assertThat(inbox.getValue().isNew()).isTrue();
    }

    @Test
    void duplicateEventIsIgnored() {
        CustomerEvent event = event(CustomerEventType.CUSTOMER_UPDATED);
        given(processedEvents.existsById(event.eventId())).willReturn(true);

        Optional<Notification> result = underTest.handle(event);

        assertThat(result).isEmpty();
        verify(processedEvents, never()).saveAndFlush(any());
        verifyNoInteractions(notifications, factory, sender);
        assertThat(meterRegistry.get("notifications.duplicates").counter().count()).isEqualTo(1.0);
    }

    @Test
    void sentNotificationIsCountedByType() {
        CustomerEvent event = event(CustomerEventType.CUSTOMER_REGISTERED);
        Notification notification = mock(Notification.class);
        given(notification.getType()).willReturn(NotificationType.WELCOME);
        given(factory.create(any())).willReturn(notification);
        given(notifications.save(notification)).willReturn(notification);

        underTest.handle(event);
        underTest.handle(event(CustomerEventType.CUSTOMER_REGISTERED)); // a second, different event

        assertThat(meterRegistry.get("notifications.sent").tag("type", "WELCOME").counter().count())
                .isEqualTo(2.0);
        // nothing was skipped, so the duplicate counter exists but is still 0
        assertThat(meterRegistry.get("notifications.duplicates").counter().count()).isZero();
    }

    @Test
    void sendFailureIsNotSwallowedSoTheTransactionRollsBackAndKafkaRetries() {
        CustomerEvent event = event(CustomerEventType.CUSTOMER_DELETED);
        Notification notification = mock(Notification.class);
        given(factory.create(event)).willReturn(notification);
        given(notifications.save(notification)).willReturn(notification);
        willThrow(new IllegalStateException("SMTP down")).given(sender).send(notification);

        assertThatThrownBy(() -> underTest.handle(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SMTP down");
        // a failed send must not be counted as sent
        assertThat(meterRegistry.find("notifications.sent").counter()).isNull();
    }
}
