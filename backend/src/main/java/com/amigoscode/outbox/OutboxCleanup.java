package com.amigoscode.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Housekeeping: published outbox rows are only kept for {@code app.outbox.retention}. */
@Component
@ConditionalOnBooleanProperty(name = "app.outbox.relay.enabled", matchIfMissing = true)
public class OutboxCleanup {

    private static final Logger log = LoggerFactory.getLogger(OutboxCleanup.class);

    private final OutboxRepository outboxRepository;
    private final OutboxProperties properties;

    public OutboxCleanup(OutboxRepository outboxRepository, OutboxProperties properties) {
        this.outboxRepository = outboxRepository;
        this.properties = properties;
    }

    @Scheduled(cron = "${app.outbox.cleanup-cron:0 0 3 * * *}")
    public int purgePublished() {
        int deleted = outboxRepository.deletePublishedBefore(Instant.now().minus(properties.retention()));
        log.info("Purged {} published outbox event(s)", deleted);
        return deleted;
    }
}
