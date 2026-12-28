package com.amigoscode.assistant.course;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Index the course when the app starts. Because ingest is idempotent this is cheap after the
 * first run: unchanged chunks are skipped by hash, so only edited sections are re-embedded.
 * A missing corpus is logged, not fatal: activity search still works without it.
 */
@Component
@ConditionalOnProperty(name = "assistant.corpus.ingest-on-startup", havingValue = "true")
public class IngestOnStartup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestOnStartup.class);

    private final CourseIngestService ingestService;

    public IngestOnStartup(CourseIngestService ingestService) {
        this.ingestService = ingestService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            ingestService.ingest();
        } catch (IllegalStateException e) {
            log.warn("Skipping course ingest: {}", e.getMessage());
        }
    }
}
