package com.amigoscode.e2e.support.infra;

import org.testcontainers.containers.Network;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.Map;

/**
 * The stateful infrastructure: ONE Postgres server with two databases (database-per-service,
 * created by the very same docker/postgres/init.sql that docker-compose uses) and ONE Kafka broker
 * (KRaft, no ZooKeeper). Both join a shared Docker {@link Network}, so apps running as containers
 * can reach them by alias, while apps running on the host use the mapped random ports.
 *
 * <p>Data directories live on tmpfs (RAM): faster, nothing left on disk, and it works even when
 * the Docker VM disk is full.
 */
public final class Infrastructure implements AutoCloseable {

    public static final String POSTGRES_ALIAS = "postgres";
    public static final String KAFKA_ALIAS = "kafka";
    private static final String KAFKA_INTERNAL_LISTENER = KAFKA_ALIAS + ":19092";
    public static final String DB_USER = "amigoscode";
    public static final String DB_PASSWORD = "password";

    private final Network network = Network.newNetwork();

    private final PostgreSQLContainer postgres;
    private final KafkaContainer kafka;

    public Infrastructure(Path repoRoot) {
        postgres = new PostgreSQLContainer("postgres:19.0-alpine")
                .withUsername(DB_USER)
                .withPassword(DB_PASSWORD)
                // the default database ("test") is only used by Testcontainers' readiness check;
                // init.sql creates "customer" and "notification" on first start
                .withCopyFileToContainer(
                        MountableFile.forHostPath(repoRoot.resolve("docker/postgres/init.sql")),
                        "/docker-entrypoint-initdb.d/init.sql")
                .withTmpFs(Map.of("/var/lib/postgresql", "rw"))
                .withNetwork(network)
                .withNetworkAliases(POSTGRES_ALIAS);

        kafka = new KafkaContainer("apache/kafka:4.4.0")
                // an extra listener that containers on the network can use (kafka:19092);
                // getBootstrapServers() still returns the host-mapped listener
                .withListener(KAFKA_INTERNAL_LISTENER)
                .withEnv("KAFKA_LOG_DIRS", "/var/lib/kafka/data")
                // apache/kafka runs as a non-root user: tmpfs must be world-writable (1777)
                .withTmpFs(Map.of(
                        "/var/lib/kafka/data", "rw,mode=1777",
                        "/opt/kafka/logs", "rw,mode=1777"))
                .withNetwork(network)
                .withNetworkAliases(KAFKA_ALIAS);
    }

    /** Starts both containers in parallel. */
    public Infrastructure start() {
        Startables.deepStart(postgres, kafka).join();
        return this;
    }

    public Network network() {
        return network;
    }

    /** JDBC URL for a process on THIS machine (mapped port). */
    public String jdbcUrlFromHost(String database) {
        return "jdbc:postgresql://%s:%d/%s".formatted(
                postgres.getHost(), postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), database);
    }

    /** JDBC URL for a container on the shared network (alias + container port). */
    public String jdbcUrlFromNetwork(String database) {
        return "jdbc:postgresql://%s:5432/%s".formatted(POSTGRES_ALIAS, database);
    }

    public String kafkaBootstrapFromHost() {
        return kafka.getBootstrapServers();
    }

    public String kafkaBootstrapFromNetwork() {
        return KAFKA_INTERNAL_LISTENER;
    }

    @Override
    public void close() {
        kafka.stop();
        postgres.stop();
        network.close();
    }
}
