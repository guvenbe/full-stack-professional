package com.amigoscode.assistant.support;

import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import org.testcontainers.containers.BindMode;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

/**
 * One real Postgres 19 + pgvector 1.0 container per test JVM (singleton container pattern), with
 * the schema applied by the same Flyway migration production uses.
 * <p>
 * tmpfs: the database lives in RAM. Faster, and nothing is written to Docker's (nearly full) disk.
 * <p>
 * The plain JDBC tests use it without Spring ({@link #jdbc()}); the Spring integration tests hand
 * the same container to Boot through {@code @ServiceConnection}.
 */
public final class PgvectorDatabase {

    public static final DockerImageName IMAGE =
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg19").asCompatibleSubstituteFor("postgres");

    public static final PostgreSQLContainer POSTGRES = container();

    /**
     * Normally: the pgvector image. Escape hatch for machines that can't pull it (we hit a full
     * Docker disk while writing Chapter 17): set PGVECTOR_EXTENSION_ROOT to a folder with the files
     * of the pgvector Debian package for Postgres 18 (usr/lib/postgresql/18/lib/vector.so and
     * usr/share/postgresql/18/extension/vector*), and the official postgres:18 image is used with
     * those files bind-mounted read-only. Nothing is written to Docker's disk either way.
     */
    private static PostgreSQLContainer container() {
        String extensionRoot = System.getenv("PGVECTOR_EXTENSION_ROOT");
        if (extensionRoot == null || extensionRoot.isBlank()) {
            return new PostgreSQLContainer(IMAGE).withTmpFs(Map.of("/var/lib/postgresql", "rw"));
        }
        var c = new PostgreSQLContainer(DockerImageName.parse("postgres:18").asCompatibleSubstituteFor("postgres"))
                .withTmpFs(Map.of("/var/lib/postgresql", "rw"));
        Path root = Path.of(extensionRoot);
        c.withFileSystemBind(root.resolve("usr/lib/postgresql/18/lib/vector.so").toString(),
                "/usr/lib/postgresql/18/lib/vector.so", BindMode.READ_ONLY);
        Path ext = root.resolve("usr/share/postgresql/18/extension");
        try (Stream<Path> files = Files.list(ext)) {
            files.filter(f -> f.getFileName().toString().startsWith("vector"))
                    .forEach(f -> c.withFileSystemBind(f.toString(),
                            "/usr/share/postgresql/18/extension/" + f.getFileName(), BindMode.READ_ONLY));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return c;
    }

    private static DataSource dataSource;

    private PgvectorDatabase() {
    }

    public static synchronized DataSource dataSource() {
        if (dataSource == null) {
            POSTGRES.start();
            var ds = new PGSimpleDataSource();
            ds.setUrl(POSTGRES.getJdbcUrl());
            ds.setUser(POSTGRES.getUsername());
            ds.setPassword(POSTGRES.getPassword());
            Flyway.configure().dataSource(ds).load().migrate();
            dataSource = ds;
        }
        return dataSource;
    }

    public static JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource());
    }

    public static TransactionTemplate tx() {
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource()));
    }
}
