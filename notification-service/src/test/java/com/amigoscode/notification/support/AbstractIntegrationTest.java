package com.amigoscode.notification.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

/**
 * Real Postgres + real Kafka in Docker, shared by all integration test classes
 * (singleton container pattern: started once per JVM, stopped by Ryuk at the end).
 * {@code @ServiceConnection} makes Boot point spring.datasource.* and
 * spring.kafka.bootstrap-servers at the containers - no @DynamicPropertySource needed.
 */
@SpringBootTest(properties = {
        // fast retries so the tests don't wait 1s, 2s, 4s...
        "app.kafka.retry.initial-interval=100ms",
        "app.kafka.retry.max-interval=500ms",
        "app.kafka.retry.max-retries=2"
})
public abstract class AbstractIntegrationTest {

    // tmpfs = data lives in RAM: faster tests, nothing written to Docker's disk.
    // mode=1777: the apache/kafka image runs as a non-root user, a default tmpfs is root-only.
    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19.0-alpine")
            .withTmpFs(Map.of("/var/lib/postgresql", "rw"));

    @ServiceConnection
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_LOG_DIRS", "/var/lib/kafka/data")
            .withTmpFs(Map.of("/var/lib/kafka/data", "rw,mode=1777", "/opt/kafka/logs", "rw,mode=1777"));

    static {
        POSTGRES.start();
        KAFKA.start();
    }
}
