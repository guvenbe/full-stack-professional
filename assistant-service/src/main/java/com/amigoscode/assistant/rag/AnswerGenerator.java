package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.SearchHit;

import java.util.List;
import java.util.function.Consumer;

/**
 * Port for "turn passages + question into an answer".
 * <p>
 * Adapter pattern: {@link ClaudeAnswerGenerator} adapts the Anthropic SDK to this interface;
 * {@link RetrievalOnlyAnswerGenerator} needs no LLM at all. The rest of the app (AskService,
 * the controller, the tests) only knows this interface.
 */
public interface AnswerGenerator {

    GeneratedAnswer answer(String question, List<SearchHit> passages);

    /** Same, but calls {@code onDelta} with each piece of text as soon as it exists. */
    GeneratedAnswer stream(String question, List<SearchHit> passages, Consumer<String> onDelta);

    /** false = the UI should show "LLM not configured, showing passages". */
    boolean llmBacked();
}
