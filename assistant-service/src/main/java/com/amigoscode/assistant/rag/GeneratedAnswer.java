package com.amigoscode.assistant.rag;

/**
 * @param text    the answer (for REFUSED: a user-facing explanation, never the partial output)
 * @param outcome how generation ended
 * @param model   which model produced it ("retrieval-only" when no LLM ran). With server-side
 *                fallbacks this can differ from the model we asked for.
 */
public record GeneratedAnswer(String text, Outcome outcome, String model) {

    public enum Outcome {
        /** normal end_turn */
        ANSWERED,
        /** stop_reason "refusal": the whole fallback chain declined */
        REFUSED,
        /** stop_reason "max_tokens": the text is cut off */
        TRUNCATED,
        /** no LLM configured: the text lists the passages */
        RETRIEVAL_ONLY
    }
}
