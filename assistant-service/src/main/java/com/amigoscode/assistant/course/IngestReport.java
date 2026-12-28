package com.amigoscode.assistant.course;

/**
 * What one ingest run did. Run it twice on an unchanged corpus and the second report says
 * inserted=0, deleted=0: that's the idempotency we want.
 */
public record IngestReport(int files, int chunks, int inserted, int unchanged, int deleted, long millis) {
}
