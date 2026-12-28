package com.amigoscode.assistant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * Binds {@code assistant.*} from application.yml.
 */
@ConfigurationProperties(prefix = "assistant")
public record AssistantProperties(Corpus corpus, Chunking chunking, Retrieval retrieval,
                                  Embedding embedding, Llm llm, Kafka kafka) {

    /**
     * @param path a plain filesystem path. Bound as a String on purpose: Spring's String-to-Path
     *             conversion goes through its Resource loader, which rejects relative paths such as
     *             "../tutorial" when the app runs from a jar.
     */
    public record Corpus(String path, boolean ingestOnStartup) {
        public Path dir() {
            return Path.of(path);
        }
    }

    public record Chunking(int targetTokens, int maxTokens, int overlapTokens) {
    }

    /**
     * @param topK       passages that end up in the prompt
     * @param candidates depth of each ranked list (vector and keyword) before fusion
     * @param rrfK       the constant k in RRF's 1 / (k + rank)
     * @param efSearch   HNSW candidate list size at query time
     */
    public record Retrieval(int topK, int candidates, int rrfK, int efSearch) {
    }

    public record Embedding(String cacheDir) {
    }

    public enum Provider { AUTO, CLAUDE, RETRIEVAL_ONLY }

    /**
     * @param provider        auto / claude / retrieval-only
     * @param model           Claude model id
     * @param effort          low / medium / high / xhigh / max (Opus 5.5 defaults to medium; we set it explicitly)
     * @param maxTokens       output cap for the non-streaming call
     * @param streamMaxTokens output cap for the streaming call (streaming avoids HTTP timeouts on long outputs)
     */
    public record Llm(Provider provider, String model, String effort, long maxTokens, long streamMaxTokens) {
    }

    public record Kafka(String topic, int partitions) {
    }
}
