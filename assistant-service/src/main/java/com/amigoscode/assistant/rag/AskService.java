package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.RetrievalService;
import com.amigoscode.assistant.course.SearchHit;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Retrieval-Augmented Generation in three lines: retrieve -> generate -> attach sources.
 */
@Service
public class AskService {

    static final String NOTHING_FOUND = "I couldn't find anything in the course about that yet.";

    private final RetrievalService retrieval;
    private final AnswerGenerator generator;

    public AskService(RetrievalService retrieval, AnswerGenerator generator) {
        this.retrieval = retrieval;
        this.generator = generator;
    }

    public AskResponse ask(String question) {
        List<SearchHit> hits = retrieval.retrieve(question);
        if (hits.isEmpty()) {
            return new AskResponse(question, NOTHING_FOUND, GeneratedAnswer.Outcome.ANSWERED, null,
                    generator.llmBacked(), List.of());
        }
        GeneratedAnswer answer = generator.answer(question, hits);
        return response(question, answer, hits);
    }

    /** Streams text through {@code onDelta}; the returned response (with sources) comes at the end. */
    public AskResponse askStreaming(String question, Consumer<String> onDelta) {
        List<SearchHit> hits = retrieval.retrieve(question);
        if (hits.isEmpty()) {
            onDelta.accept(NOTHING_FOUND);
            return new AskResponse(question, NOTHING_FOUND, GeneratedAnswer.Outcome.ANSWERED, null,
                    generator.llmBacked(), List.of());
        }
        GeneratedAnswer answer = generator.stream(question, hits, onDelta);
        return response(question, answer, hits);
    }

    private AskResponse response(String question, GeneratedAnswer answer, List<SearchHit> hits) {
        Set<Integer> cited = CitationParser.cited(answer.text(), hits.size());
        List<SourceRef> sources = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            // retrieval-only "answers" list every passage, so they all count as cited
            boolean isCited = answer.outcome() == GeneratedAnswer.Outcome.RETRIEVAL_ONLY || cited.contains(i + 1);
            sources.add(SourceRef.of(i + 1, hits.get(i), isCited));
        }
        return new AskResponse(question, answer.text(), answer.outcome(), answer.model(),
                generator.llmBacked(), sources);
    }
}
