package com.amigoscode.notification.notification;

import com.amigoscode.notification.event.CustomerEventType;
import com.amigoscode.notification.inbox.ProcessedEvent;
import com.amigoscode.notification.inbox.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JPA slice against a REAL Postgres (not H2): Flyway runs V1, Hibernate validates the
 * mapping against it, and the UNIQUE / PRIMARY KEY constraints are the real thing.
 */
@DataJpaTest
@Testcontainers
class NotificationRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:19.0-alpine")
            .withTmpFs(Map.of("/var/lib/postgresql", "rw")); // data in RAM: faster

    @Autowired
    private NotificationRepository notifications;

    @Autowired
    private ProcessedEventRepository processedEvents;

    private static Notification notification(long customerId, NotificationType type, Instant sentAt) {
        return new Notification(UUID.randomUUID(), customerId, "c%d@amigoscode.com".formatted(customerId),
                "Customer " + customerId, type, "subject", "message", sentAt);
    }

    @Test
    void findAllReturnsNewestFirstAndPages() {
        Instant t0 = Instant.parse("2026-12-13T10:00:00Z");
        notifications.saveAll(java.util.List.of(
                notification(1, NotificationType.WELCOME, t0),
                notification(1, NotificationType.PROFILE_UPDATED, t0.plusSeconds(60)),
                notification(2, NotificationType.WELCOME, t0.plusSeconds(120))));

        var firstPage = notifications.findAllByOrderBySentAtDescIdDesc(PageRequest.of(0, 2));
        var secondPage = notifications.findAllByOrderBySentAtDescIdDesc(PageRequest.of(1, 2));

        assertThat(firstPage).extracting(Notification::getSentAt)
                .containsExactly(t0.plusSeconds(120), t0.plusSeconds(60));
        assertThat(secondPage).extracting(Notification::getSentAt).containsExactly(t0);
    }

    @Test
    void findByCustomerIdOnlyReturnsThatCustomer() {
        Instant t0 = Instant.parse("2026-12-13T10:00:00Z");
        notifications.saveAll(java.util.List.of(
                notification(10, NotificationType.WELCOME, t0),
                notification(10, NotificationType.GOODBYE, t0.plusSeconds(5)),
                notification(11, NotificationType.WELCOME, t0)));

        assertThat(notifications.findByCustomerIdOrderBySentAtDescIdDesc(10L))
                .extracting(Notification::getType)
                .containsExactly(NotificationType.GOODBYE, NotificationType.WELCOME);
    }

    @Test
    void eventIdIsUniqueInNotificationTable() {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();
        notifications.saveAndFlush(new Notification(eventId, 1L, "a@b.com", "A",
                NotificationType.WELCOME, "s", "m", now));

        assertThatThrownBy(() -> notifications.saveAndFlush(new Notification(eventId, 1L, "a@b.com", "A",
                NotificationType.WELCOME, "s", "m", now)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void processedEventPrimaryKeyRejectsDuplicates() {
        UUID eventId = UUID.randomUUID();
        processedEvents.saveAndFlush(new ProcessedEvent(eventId, CustomerEventType.CUSTOMER_REGISTERED, Instant.now()));

        assertThat(processedEvents.existsById(eventId)).isTrue();
        // Because ProcessedEvent implements Persistable (isNew = true) this is an INSERT, not a merge,
        // so the database's PRIMARY KEY constraint does the deduplication for us.
        assertThatThrownBy(() -> processedEvents.saveAndFlush(
                new ProcessedEvent(eventId, CustomerEventType.CUSTOMER_REGISTERED, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
