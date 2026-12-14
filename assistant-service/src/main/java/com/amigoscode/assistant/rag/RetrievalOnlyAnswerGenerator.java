package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.course.SearchHit;

import java.util.List;
import java.util.function.Consumer;

/**
 * The fallback when no Claude credentials are configured: still useful (hybrid search found the
 * right sections), costs nothing, and makes the whole app runnable for anyone who clones it.
 */
public class RetrievalOnlyAnswerGenerator implements AnswerGenerator {

    static final String NOTE = "Claude isn't configured on this server (no ANTHROPIC_API_KEY and no "
            + "`ant auth login` profile), so here are the most relevant course passages instead:";
    private static final int SNIPPET = 280;

    @Override
    public GeneratedAnswer answer(String question, List<SearchHit> passages) {
        StringBuilder sb = new StringBuilder(NOTE).append("\n\n");
        for (int i = 0; i < passages.size(); i++) {
            SearchHit p = passages.get(i);
            sb.append("[").append(i + 1).append("] **").append(p.title()).append("**\n")
                    .append(snippet(p.content())).append("\n\n");
        }
        return new GeneratedAnswer(sb.toString().strip(), GeneratedAnswer.Outcome.RETRIEVAL_ONLY, "retrieval-only");
    }

    @Override
    public GeneratedAnswer stream(String question, List<SearchHit> passages, Consumer<String> onDelta) {
        GeneratedAnswer answer = answer(question, passages);
        // one "delta" per paragraph: the UI code path is identical to the streaming LLM path
        for (String paragraph : answer.text().split("(?<=\n\n)")) {
            onDelta.accept(paragraph);
        }
        return answer;
    }

    @Override
    public boolean llmBacked() {
        return false;
    }

    static String snippet(String content) {
        String flat = content.replaceAll("\\s+", " ").strip();
        return flat.length() <= SNIPPET ? flat : flat.substring(0, SNIPPET).strip() + "…";
    }
}
