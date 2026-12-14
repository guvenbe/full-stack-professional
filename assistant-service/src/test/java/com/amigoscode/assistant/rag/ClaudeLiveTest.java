package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.support.TestHits;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ONE real call to Claude. Off by default because it costs money and needs credentials:
 * <pre>
 *   ant auth login            # or: export ANTHROPIC_API_KEY=...
 *   ANTHROPIC_LIVE_TEST=true mvn -Dtest=ClaudeLiveTest test
 * </pre>
 * Effort "low" and a small question keep it cheap.
 */
@EnabledIfEnvironmentVariable(named = "ANTHROPIC_LIVE_TEST", matches = "true")
class ClaudeLiveTest {

    @Test
    void answersFromTheSourcesWithCitations() {
        var settings = new AssistantProperties.Llm(AssistantProperties.Provider.CLAUDE,
                System.getenv().getOrDefault("ASSISTANT_LLM_MODEL", "claude-opus-5-5"), "low", 2000, 4000);
        var generator = new ClaudeAnswerGenerator(AnthropicOkHttpClient.fromEnv(), settings);
        List<String> deltas = new ArrayList<>();

        GeneratedAnswer answer = generator.stream(
                "Does @Transactional roll back on a checked exception? One sentence.", TestHits.twoHits(), deltas::add);

        System.out.println("model=" + answer.model() + " outcome=" + answer.outcome() + " deltas=" + deltas.size());
        System.out.println(answer.text());
        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.ANSWERED);
        assertThat(CitationParser.cited(answer.text(), 2)).contains(1);
    }
}
