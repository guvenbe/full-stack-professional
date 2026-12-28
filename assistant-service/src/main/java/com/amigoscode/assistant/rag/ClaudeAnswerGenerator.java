package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.course.SearchHit;
import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral;
import com.anthropic.models.beta.messages.BetaContentBlock;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlockParam;
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive;
import com.anthropic.models.beta.messages.MessageCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Claude via the official Anthropic Java SDK.
 * <ul>
 *   <li><b>Beta messages endpoint</b> ({@code client.beta().messages()}): needed for the server-side
 *       refusal fallback ({@code betas: ["server-side-fallback-2026-07-01"]}, {@code fallbacks: "default"}).
 *       If the requested model declines, the API retries on the fallback model Anthropic recommends
 *       for that category, in the same round trip.</li>
 *   <li><b>Adaptive thinking</b>: Claude decides how much to think; {@code effort} (in output_config)
 *       sets the depth/cost dial. Opus 5.5 defaults to medium; we set it explicitly from config.</li>
 *   <li><b>Prompt caching</b>: cache_control on the frozen system prompt.</li>
 *   <li><b>stop_reason first</b>: a refusal is an HTTP 200 with stop_reason "refusal" and possibly
 *       empty or partial content, so we branch on stop_reason BEFORE reading content.</li>
 * </ul>
 */
public class ClaudeAnswerGenerator implements AnswerGenerator {

    private static final Logger log = LoggerFactory.getLogger(ClaudeAnswerGenerator.class);

    static final String REFUSAL_MESSAGE = "Claude declined to answer this question, so there is no "
            + "answer to show. Try rephrasing it as a question about the course material.";

    private final AnthropicClient client;
    private final AssistantProperties.Llm settings;

    public ClaudeAnswerGenerator(AnthropicClient client, AssistantProperties.Llm settings) {
        this.client = client;
        this.settings = settings;
    }

    MessageCreateParams params(String question, List<SearchHit> passages, long maxTokens) {
        return MessageCreateParams.builder()
                .model(settings.model())
                .maxTokens(maxTokens)
                .thinking(BetaThinkingConfigAdaptive.builder().build())
                .outputConfig(BetaOutputConfig.builder()
                        .effort(BetaOutputConfig.Effort.of(settings.effort()))
                        .build())
                // stable prefix -> cached; the per-request sources + question come after it
                .systemOfBetaTextBlockParams(List.of(BetaTextBlockParam.builder()
                        .text(PromptBuilder.SYSTEM_PROMPT)
                        .cacheControl(BetaCacheControlEphemeral.builder().build())
                        .build()))
                .addUserMessage(PromptBuilder.userMessage(question, passages))
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .build();
    }

    @Override
    public GeneratedAnswer answer(String question, List<SearchHit> passages) {
        BetaMessage message = client.beta().messages().create(params(question, passages, settings.maxTokens()));
        String model = message.model().asString();
        Optional<BetaStopReason> stop = message.stopReason();

        if (stop.isPresent() && isRefusal(stop.get())) {
            message.stopDetails().ifPresent(d -> log.warn("Claude refused: {}", d));
            return new GeneratedAnswer(REFUSAL_MESSAGE, GeneratedAnswer.Outcome.REFUSED, model);
        }
        String text = message.content().stream()
                .map(BetaContentBlock::text)
                .flatMap(Optional::stream)
                .map(t -> t.text())
                .collect(Collectors.joining());
        logUsage(message);
        return new GeneratedAnswer(text, outcome(stop), model);
    }

    @Override
    public GeneratedAnswer stream(String question, List<SearchHit> passages, Consumer<String> onDelta) {
        StringBuilder text = new StringBuilder();
        String model = settings.model();
        BetaStopReason stop = null;

        try (StreamResponse<BetaRawMessageStreamEvent> stream =
                     client.beta().messages().createStreaming(params(question, passages, settings.streamMaxTokens()))) {
            for (BetaRawMessageStreamEvent event : (Iterable<BetaRawMessageStreamEvent>) stream.stream()::iterator) {
                // message_start names the model that is actually answering (a fallback model, if one kicked in)
                if (event.messageStart().isPresent()) {
                    model = event.messageStart().get().message().model().asString();
                }
                // text deltas: forward immediately. Thinking deltas are ignored (display is omitted by default).
                event.contentBlockDelta()
                        .flatMap(d -> d.delta().text())
                        .ifPresent(t -> {
                            text.append(t.text());
                            onDelta.accept(t.text());
                        });
                // message_delta carries the final stop_reason
                if (event.messageDelta().isPresent()) {
                    stop = event.messageDelta().get().delta().stopReason().orElse(stop);
                }
            }
        }

        if (stop != null && isRefusal(stop)) {
            // mid-stream refusal: the client already received partial text and must discard it
            return new GeneratedAnswer(REFUSAL_MESSAGE, GeneratedAnswer.Outcome.REFUSED, model);
        }
        return new GeneratedAnswer(text.toString(), outcome(Optional.ofNullable(stop)), model);
    }

    @Override
    public boolean llmBacked() {
        return true;
    }

    private static boolean isRefusal(BetaStopReason stop) {
        return BetaStopReason.REFUSAL.equals(stop);
    }

    private static GeneratedAnswer.Outcome outcome(Optional<BetaStopReason> stop) {
        return stop.filter(BetaStopReason.MAX_TOKENS::equals).isPresent()
                ? GeneratedAnswer.Outcome.TRUNCATED
                : GeneratedAnswer.Outcome.ANSWERED;
    }

    private static void logUsage(BetaMessage message) {
        var usage = message.usage();
        log.info("Claude usage: input={} output={} cacheWrite={} cacheRead={}",
                usage.inputTokens(), usage.outputTokens(),
                usage.cacheCreationInputTokens().orElse(0L), usage.cacheReadInputTokens().orElse(0L));
    }
}
