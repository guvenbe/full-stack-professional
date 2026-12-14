package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.support.TestHits;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RetrievalOnlyAnswerGeneratorTest {

    private final RetrievalOnlyAnswerGenerator generator = new RetrievalOnlyAnswerGenerator();

    @Test
    void listsThePassagesWithANote() {
        GeneratedAnswer answer = generator.answer("q", TestHits.twoHits());

        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.RETRIEVAL_ONLY);
        assertThat(answer.model()).isEqualTo("retrieval-only");
        assertThat(answer.text()).startsWith(RetrievalOnlyAnswerGenerator.NOTE)
                .contains("[1] **Chapter 1: Title 1 › Rollback rules**")
                .contains("[2] **Chapter 2: Title 2 › The idempotent consumer (inbox)**");
        assertThat(generator.llmBacked()).isFalse();
    }

    @Test
    void streamingEmitsTheSameTextInPieces() {
        List<String> deltas = new ArrayList<>();
        GeneratedAnswer answer = generator.stream("q", TestHits.twoHits(), deltas::add);

        assertThat(deltas).hasSizeGreaterThan(1);
        assertThat(String.join("", deltas)).isEqualTo(answer.text());
    }

    @Test
    void longPassagesAreSnippeted() {
        String snippet = RetrievalOnlyAnswerGenerator.snippet("word ".repeat(200));
        assertThat(snippet).hasSizeLessThanOrEqualTo(281).endsWith("…");
        assertThat(RetrievalOnlyAnswerGenerator.snippet(" short\n text ")).isEqualTo("short text");
    }
}
