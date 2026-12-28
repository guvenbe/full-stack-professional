package com.amigoscode.notification.notification;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.inbox.ProcessedEvent;
import com.amigoscode.notification.inbox.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Command side: reacts to customer events.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRepository notifications;
    private final NotificationFactory factory;
    private final NotificationSender sender;
    private final Clock clock;
    private final NotificationMetrics metrics;

    public NotificationService(ProcessedEventRepository processedEvents,
                               NotificationRepository notifications,
                               NotificationFactory factory,
                               NotificationSender sender,
                               Clock clock,
                               NotificationMetrics metrics) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.factory = factory;
        this.sender = sender;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Pattern: Idempotent Consumer (Inbox). The backend publishes through a transactional
     * outbox relay, so delivery is AT-LEAST-ONCE: the same event can arrive more than once.
     * <p>
     * Everything happens in ONE database transaction:
     * <ol>
     *   <li>pre-check: eventId already in processed_event? -> skip (fast path)</li>
     *   <li>INSERT processed_event (event_id is the PK: a concurrent duplicate fails here)</li>
     *   <li>INSERT notification</li>
     *   <li>send the notification</li>
     * </ol>
     * If anything throws (e.g. the sender is down), the whole transaction rolls back - neither
     * row is kept - the exception reaches the Kafka container, the offset is NOT committed and
     * the DefaultErrorHandler redelivers the record (retry with backoff, then dead letter topic).
     * <p>
     * Trade-off: sending happens before COMMIT. If the commit itself failed after a successful
     * send, the retry would send again (at-least-once sending). For a real email provider you
     * would pass the eventId as an idempotency key.
     *
     * @return the stored notification, or empty if the event was a duplicate
     */
    @Transactional
    public Optional<Notification> handle(CustomerEvent event) {
        if (processedEvents.existsById(event.eventId())) {
            log.info("Skipping duplicate event {} ({})", event.eventId(), event.type());
            metrics.duplicate();
            return Optional.empty();
        }
        processedEvents.saveAndFlush(new ProcessedEvent(event.eventId(), event.type(), Instant.now(clock)));
        Notification saved = notifications.save(factory.create(event));
        sender.send(saved);
        metrics.sent(saved.getType());
        // logfmt-style key=value pairs: LogQL's `| logfmt` parser can turn them into labels
        log.info("processed event_id={} event_type={} notification_type={} notification_id={}",
                event.eventId(), event.type(), saved.getType(), saved.getId());
        return Optional.of(saved);
    }
}
