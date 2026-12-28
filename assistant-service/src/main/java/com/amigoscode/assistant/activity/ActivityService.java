package com.amigoscode.assistant.activity;

import com.amigoscode.assistant.embedding.Embedder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    private final ActivityRepository repository;
    private final Embedder embedder;

    public ActivityService(ActivityRepository repository, Embedder embedder) {
        this.repository = repository;
        this.embedder = embedder;
    }

    /**
     * At-least-once delivery means we WILL see some events twice. The exists() check skips the
     * (comparatively expensive) embedding for an obvious duplicate; ON CONFLICT DO NOTHING is
     * what actually guarantees one row per event even if two deliveries race.
     */
    public boolean index(CustomerEvent event) {
        if (repository.exists(event.eventId())) {
            log.debug("Duplicate event {} skipped", event.eventId());
            return false;
        }
        String sentence = ActivitySentences.describe(event);
        boolean inserted = repository.insertIfAbsent(event, sentence, embedder.embed(sentence));
        log.info("Indexed {} for customer {}: {}", event.type(), event.customerId(), inserted ? "new" : "duplicate");
        return inserted;
    }

    public List<ActivityHit> search(String query, int limit) {
        return repository.search(embedder.embed(query), limit);
    }
}
