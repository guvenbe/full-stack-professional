package com.amigoscode.testsupport;

import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

/**
 * "Singleton containers" pattern: one Postgres and one Kafka for the WHOLE test
 * JVM, started once on first use and stopped by Testcontainers' Ryuk sidecar
 * when the JVM exits. Much faster than @Testcontainers/@Container, which starts
 * and stops containers for every test class.
 * <p>
 * Tip: with {@code testcontainers.reuse.enable=true} in ~/.testcontainers.properties
 * you could add {@code .withReuse(true)} to keep them alive between runs.
 */
public final class SharedContainers {

    // Testcontainers 2.x: package org.testcontainers.postgresql, no more generic self-type
    public static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:19.0-alpine")
                    .withDatabaseName("amigoscode-test")
                    .withUsername("amigoscode")
                    .withPassword("password")
                    // tmpfs: the data directory lives in RAM. Faster, and nothing is written to Docker's disk.
                    // Since Postgres 18 the image keeps data under /var/lib/postgresql/<major>/docker.
                    .withTmpFs(Map.of("/var/lib/postgresql", "rw"));

    // org.testcontainers.kafka.KafkaContainer runs the official apache/kafka image in KRaft mode
    public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_LOG_DIRS", "/var/lib/kafka/data")
            // mode=1777: the apache/kafka image runs as a non-root user, a default tmpfs is root-only
            .withTmpFs(Map.of("/var/lib/kafka/data", "rw,mode=1777", "/opt/kafka/logs", "rw,mode=1777"));

    static {
        // start both in parallel
        Startables.deepStart(POSTGRES, KAFKA).join();
    }

    private SharedContainers() {
    }
}
