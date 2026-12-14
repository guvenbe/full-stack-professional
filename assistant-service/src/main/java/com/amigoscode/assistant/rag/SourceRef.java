package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.SearchHit;

/**
 * A numbered source as the client sees it. {@code index} matches the [n] in the answer.
 */
public record SourceRef(int index, String chapterFile, String sectionId, String title, String url,
                        String snippet, boolean cited) {

    static SourceRef of(int index, SearchHit hit, boolean cited) {
        return new SourceRef(index, hit.chapterFile(), hit.sectionId(), hit.title(), hit.url(),
                RetrievalOnlyAnswerGenerator.snippet(hit.content()), cited);
    }
}
