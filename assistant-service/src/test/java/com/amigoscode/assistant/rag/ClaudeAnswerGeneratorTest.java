package com.amigoscode.assistant.rag;

import com.amigoscode.assistant.config.AssistantProperties;
import com.amigoscode.assistant.support.TestHits;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The adapter against a fake Claude API: a JDK HttpServer on a random local port. The real SDK
 * sends real HTTP, so we can assert on the exact JSON body and headers it produces, and feed it
 * canned responses (normal, refusal, max_tokens, and an SSE stream). No API key, no cost.
 */
class ClaudeAnswerGeneratorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private final List<Map<String, String>> requestHeaders = new CopyOnWriteArrayList<>();
    private final List<JsonNode> requestBodies = new CopyOnWriteArrayList<>();
    private final List<String> requestPaths = new CopyOnWriteArrayList<>();
    private volatile String responseContentType = "application/json";
    private volatile String responseBody = "{}";

    private ClaudeAnswerGenerator generator;

    @BeforeEach
    void startFakeApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPaths.add(exchange.getRequestURI().toString());
            requestHeaders.add(Map.of(
                    "anthropic-beta", String.valueOf(exchange.getRequestHeaders().getFirst("anthropic-beta")),
                    "credential", String.valueOf(exchange.getRequestHeaders().getFirst("x-api-key"))
                            + " " + exchange.getRequestHeaders().getFirst("Authorization")));
            requestBodies.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", responseContentType);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        AnthropicClient client = AnthropicOkHttpClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .apiKey("test-key")
                .maxRetries(0)
                .build();
        var settings = new AssistantProperties.Llm(AssistantProperties.Provider.CLAUDE,
                "claude-opus-5-5", "medium", 16000, 64000);
        generator = new ClaudeAnswerGenerator(client, settings);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void respondJson(String body) {
        responseContentType = "application/json";
        responseBody = body;
    }

    private static String message(String model, String contentJson, String stopReason, String extra) {
        return """
                {"id":"msg_01","type":"message","role":"assistant","model":"%s","content":%s,
                 "stop_reason":"%s","stop_sequence":null%s,
                 "usage":{"input_tokens":812,"output_tokens":42,"cache_creation_input_tokens":0,"cache_read_input_tokens":700}}
                """.formatted(model, contentJson, stopReason, extra);
    }

    @Test
    void sendsTheRequestTheSkillAsksFor() {
        respondJson(message("claude-opus-5-5", "[{\"type\":\"text\",\"text\":\"Use rollbackFor [1].\"}]", "end_turn", ""));

        generator.answer("How do I roll back?", TestHits.twoHits());

        JsonNode body = requestBodies.getFirst();
        assertThat(requestPaths.getFirst()).startsWith("/v1/messages");
        assertThat(body.get("model").asString()).isEqualTo("claude-opus-5-5");
        assertThat(body.get("max_tokens").asLong()).isEqualTo(16000);
        assertThat(body.get("stream")).isNull();
        // adaptive thinking + explicit effort
        assertThat(body.at("/thinking/type").asString()).isEqualTo("adaptive");
        assertThat(body.at("/output_config/effort").asString()).isEqualTo("medium");
        // server-side refusal fallback: body field + beta header
        assertThat(body.get("fallbacks").asString()).isEqualTo("default");
        assertThat(requestHeaders.getFirst().get("anthropic-beta")).contains("server-side-fallback-2026-07-01");
        // the credential travels in a header (which one depends on the credential type), never in the body
        assertThat(requestHeaders.getFirst().get("credential")).contains("test-key");
        // prompt caching on the frozen system prompt
        assertThat(body.at("/system/0/text").asString()).isEqualTo(PromptBuilder.SYSTEM_PROMPT);
        assertThat(body.at("/system/0/cache_control/type").asString()).isEqualTo("ephemeral");
        // the per-request part is the user turn, after the breakpoint
        assertThat(body.at("/messages/0/role").asString()).isEqualTo("user");
        assertThat(body.at("/messages/0/content").asString())
                .contains("<source index=\"1\"").contains("<question>How do I roll back?</question>");
    }

    @Test
    void returnsTheTextOfANormalAnswer() {
        respondJson(message("claude-opus-5-5",
                "[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"sig\"},{\"type\":\"text\",\"text\":\"Use rollbackFor [1].\"}]",
                "end_turn", ""));

        GeneratedAnswer answer = generator.answer("q", TestHits.twoHits());

        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.ANSWERED);
        assertThat(answer.text()).isEqualTo("Use rollbackFor [1].");
        assertThat(answer.model()).isEqualTo("claude-opus-5-5");
    }

    @Test
    void refusalIsCheckedBeforeContent() {
        respondJson(message("claude-opus-5-5", "[]", "refusal",
                ",\"stop_details\":{\"type\":\"refusal\",\"category\":\"cyber\",\"explanation\":null}"));

        GeneratedAnswer answer = generator.answer("q", TestHits.twoHits());

        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.REFUSED);
        assertThat(answer.text()).isEqualTo(ClaudeAnswerGenerator.REFUSAL_MESSAGE);
    }

    @Test
    void reportsTheFallbackModelWhenOneAnswered() {
        respondJson(message("claude-opus-5",
                "[{\"type\":\"fallback\",\"model\":\"claude-opus-5\"},{\"type\":\"text\",\"text\":\"Answer [2].\"}]",
                "end_turn", ""));

        GeneratedAnswer answer = generator.answer("q", TestHits.twoHits());

        assertThat(answer.model()).isEqualTo("claude-opus-5");
        assertThat(answer.text()).isEqualTo("Answer [2].");
    }

    @Test
    void maxTokensIsReportedAsTruncated() {
        respondJson(message("claude-opus-5-5", "[{\"type\":\"text\",\"text\":\"Half an ans\"}]", "max_tokens", ""));

        assertThat(generator.answer("q", TestHits.twoHits()).outcome()).isEqualTo(GeneratedAnswer.Outcome.TRUNCATED);
    }

    private static String sse(String stopReason, String... deltas) {
        StringBuilder sb = new StringBuilder();
        sb.append(event("message_start", """
                {"type":"message_start","message":{"id":"msg_01","type":"message","role":"assistant",\
                "model":"claude-opus-5-5","content":[],"stop_reason":null,"stop_sequence":null,\
                "usage":{"input_tokens":812,"output_tokens":1}}}"""));
        sb.append(event("content_block_start",
                "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}"));
        for (String d : deltas) {
            sb.append(event("content_block_delta",
                    "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"" + d + "\"}}"));
        }
        sb.append(event("content_block_stop", "{\"type\":\"content_block_stop\",\"index\":0}"));
        sb.append(event("message_delta", "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + stopReason
                + "\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":9}}"));
        sb.append(event("message_stop", "{\"type\":\"message_stop\"}"));
        return sb.toString();
    }

    private static String event(String name, String data) {
        return "event: " + name + "\ndata: " + data + "\n\n";
    }

    @Test
    void streamsTextDeltasInOrder() {
        responseContentType = "text/event-stream";
        responseBody = sse("end_turn", "Use ", "rollbackFor ", "[1].");
        List<String> deltas = new ArrayList<>();

        GeneratedAnswer answer = generator.stream("q", TestHits.twoHits(), deltas::add);

        assertThat(deltas).containsExactly("Use ", "rollbackFor ", "[1].");
        assertThat(answer.text()).isEqualTo("Use rollbackFor [1].");
        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.ANSWERED);
        JsonNode body = requestBodies.getFirst();
        assertThat(body.get("stream").asBoolean()).isTrue();
        assertThat(body.get("max_tokens").asLong()).isEqualTo(64000);
        assertThat(body.get("fallbacks").asString()).isEqualTo("default");
    }

    @Test
    void midStreamRefusalReplacesThePartialText() {
        responseContentType = "text/event-stream";
        responseBody = sse("refusal", "Partial ");
        List<String> deltas = new ArrayList<>();

        GeneratedAnswer answer = generator.stream("q", TestHits.twoHits(), deltas::add);

        assertThat(deltas).containsExactly("Partial ");          // the client did see it...
        assertThat(answer.outcome()).isEqualTo(GeneratedAnswer.Outcome.REFUSED); // ...and is told to discard it
        assertThat(answer.text()).isEqualTo(ClaudeAnswerGenerator.REFUSAL_MESSAGE);
    }
}
