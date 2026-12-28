package com.amigoscode.assistant.support;

import com.amigoscode.assistant.embedding.Embedder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

/**
 * The whole app against real Postgres+pgvector and real Kafka (copied from notification-service's
 * base class, same tmpfs tricks). The real embedding model is used: the point of these tests is
 * that "who left recently?" finds a deletion by meaning.
 */
@SpringBootTest(properties = {
        "assistant.corpus.ingest-on-startup=false",
        "assistant.llm.provider=retrieval-only"
})
@Import(AbstractIntegrationTest.RealEmbedder.class)
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = PgvectorDatabase.POSTGRES;

    @ServiceConnection
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_LOG_DIRS", "/var/lib/kafka/data")
            .withTmpFs(Map.of("/var/lib/kafka/data", "rw,mode=1777", "/opt/kafka/logs", "rw,mode=1777"));

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    /**
     * Share the one loaded model with the plain JUnit tests instead of loading it twice. It is
     * wrapped (not returned directly) so Spring never calls close() on the shared instance.
     */
    @TestConfiguration
    static class RealEmbedder {
        @Bean
        @Primary
        Embedder sharedRealEmbedder() {
            return new Embedder() {
                @Override
                public int dimensions() {
                    return RealModel.EMBEDDER.dimensions();
                }

                @Override
                public float[] embed(String text) {
                    return RealModel.EMBEDDER.embed(text);
                }
            };
        }
    }
}
