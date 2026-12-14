package com.amigoscode.assistant.support;

import com.amigoscode.assistant.course.SearchHit;

import java.util.List;

public final class TestHits {

    private TestHits() {
    }

    public static SearchHit hit(int n, String file, String sectionId, String section, String content) {
        return new SearchHit(n, file, "Chapter " + n + ": Title " + n, sectionId, section, content, n, n, 0.03);
    }

    public static List<SearchHit> twoHits() {
        return List.of(
                hit(1, "05-transactions.html", "rollback", "Rollback rules",
                        "@Transactional rolls back on unchecked exceptions by default; use rollbackFor for checked ones."),
                hit(2, "08-notification-service.html", "idempotent", "The idempotent consumer (inbox)",
                        "The processed_event table records each eventId; a duplicate violates the primary key."));
    }
}
