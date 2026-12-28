package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.RetrievalService;
import com.amigoscode.assistant.support.TestHits;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AskServiceTest {

    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final AnswerGenerator generator = mock(AnswerGenerator.class);
    private final AskService service = new AskService(retrieval, generator);

    @Test
    void attachesSourcesAndMarksWhichOnesWereCited() {
        given(retrieval.retrieve("q")).willReturn(TestHits.twoHits());
        given(generator.llmBacked()).willReturn(true);
        given(generator.answer(eq("q"), anyList())).willReturn(new GeneratedAnswer(
                "Use rollbackFor [1]. Also see [7].", GeneratedAnswer.Outcome.ANSWERED, "claude-opus-5-5"));

        AskResponse response = service.ask("q");

        assertThat(response.answer()).isEqualTo("Use rollbackFor [1]. Also see [7].");
        assertThat(response.llmConfigured()).isTrue();
        assertThat(response.model()).isEqualTo("claude-opus-5-5");
        assertThat(response.sources()).extracting(SourceRef::index, SourceRef::url, SourceRef::cited).containsExactly(
                org.assertj.core.groups.Tuple.tuple(1, "05-transactions.html#rollback", true),
                org.assertj.core.groups.Tuple.tuple(2, "08-notification-service.html#idempotent", false));
    }

    @Test
    void noHitsMeansNoLlmCall() {
        given(retrieval.retrieve("q")).willReturn(List.of());

        AskResponse response = service.ask("q");

        assertThat(response.answer()).isEqualTo(AskService.NOTHING_FOUND);
        assertThat(response.sources()).isEmpty();
        verify(generator, never()).answer(any(), anyList());
    }

    @Test
    void streamingForwardsDeltasAndReturnsSourcesAtTheEnd() {
        given(retrieval.retrieve("q")).willReturn(TestHits.twoHits());
        given(generator.stream(eq("q"), anyList(), any())).willAnswer(inv -> {
            java.util.function.Consumer<String> onDelta = inv.getArgument(2);
            onDelta.accept("Hello ");
            onDelta.accept("[2]");
            return new GeneratedAnswer("Hello [2]", GeneratedAnswer.Outcome.ANSWERED, "claude-opus-5-5");
        });
        List<String> deltas = new ArrayList<>();

        AskResponse response = service.askStreaming("q", deltas::add);

        assertThat(deltas).containsExactly("Hello ", "[2]");
        assertThat(response.sources()).extracting(SourceRef::cited).containsExactly(false, true);
    }

    @Test
    void retrievalOnlyAnswersCountEverySourceAsCited() {
        given(retrieval.retrieve("q")).willReturn(TestHits.twoHits());
        given(generator.answer(eq("q"), anyList())).willReturn(
                new GeneratedAnswer("passages", GeneratedAnswer.Outcome.RETRIEVAL_ONLY, "retrieval-only"));

        assertThat(service.ask("q").sources()).extracting(SourceRef::cited).containsOnly(true);
    }
}
