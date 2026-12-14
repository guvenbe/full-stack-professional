package com.amigoscode.notification.kafka;

import com.amigoscode.notification.event.CustomerEvent;
import com.amigoscode.notification.notification.NotificationService;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CustomerEventListener {

    private static final Logger log = LoggerFactory.getLogger(CustomerEventListener.class);

    private final NotificationService notificationService;
    private final ObservationRegistry observationRegistry;

    public CustomerEventListener(NotificationService notificationService,
                                 ObservationRegistry observationRegistry) {
        this.notificationService = notificationService;
        this.observationRegistry = observationRegistry;
    }

    /**
     * The value arrives already deserialized into a {@link CustomerEvent}
     * (ErrorHandlingDeserializer -> JacksonJsonDeserializer, configured in application.yml).
     * Unparseable records never reach this method: the container hands them to the
     * DefaultErrorHandler, which dead-letters them.
     * <p>
     * {@code @Transactional}: the DB transaction spans the whole handling of one record. If this
     * method throws, the transaction rolls back first, then the exception propagates to the
     * container -> offset not committed -> retry -> DLT.
     * <p>
     * Observability: the processing runs in a {@code notification.process} Observation. One
     * Observation gives us BOTH a timer metric ({@code notification_process_seconds_*}, tagged
     * with event.type and error) and a span (child of the Kafka CONSUMER span).
     */
    @Transactional
    @KafkaListener(
            id = "customer-events-listener",
            topics = "${app.kafka.topic.customer-events}",
            groupId = "notification-service"
    )
    public void onCustomerEvent(@Payload CustomerEvent event,
                                @Header(KafkaHeaders.RECEIVED_KEY) String key) {
        // SLF4J 2 fluent API: the key/values become OTel log attributes -> Loki structured metadata
        log.atInfo()
                .addKeyValue("event.type", event.type().name())
                .addKeyValue("event.id", event.eventId().toString())
                .log("Received {} for customer {} (key={}, eventId={})",
                        event.type(), event.customerId(), key, event.eventId());
        Observation.createNotStarted("notification.process", observationRegistry)
                .contextualName("process " + event.type())
                .lowCardinalityKeyValue("event.type", event.type().name())
                .highCardinalityKeyValue("event.id", event.eventId().toString())
                .observe(() -> notificationService.handle(event));
    }
}
