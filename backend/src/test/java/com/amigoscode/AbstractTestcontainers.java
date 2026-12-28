package com.amigoscode;

import com.amigoscode.testsupport.SharedContainers;
import net.datafaker.Faker;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

/**
 * Base class for persistence tests that only need PostgreSQL.
 * <ul>
 *   <li>Plain (non-Spring) tests use {@link #getJdbcTemplate()}.</li>
 *   <li>Spring slice tests such as {@code @DataJpaTest} get their DataSource from
 *       {@code @ServiceConnection}: no more {@code @DynamicPropertySource}
 *       boilerplate for url/username/password.</li>
 * </ul>
 */
public abstract class AbstractTestcontainers {

    @ServiceConnection
    protected static final PostgreSQLContainer postgreSQLContainer = SharedContainers.POSTGRES;

    protected static final Faker FAKER = new Faker();

    private static DataSource dataSource;

    @BeforeAll
    static void beforeAll() {
        // Spring tests run Flyway themselves; plain JDBC tests need it here.
        // Flyway is idempotent, so running it again is harmless.
        Flyway.configure()
                .dataSource(postgreSQLContainer.getJdbcUrl(),
                        postgreSQLContainer.getUsername(),
                        postgreSQLContainer.getPassword())
                .load()
                .migrate();
    }

    private static synchronized DataSource getDataSource() {
        if (dataSource == null) {
            dataSource = DataSourceBuilder.create()
                    .driverClassName(postgreSQLContainer.getDriverClassName())
                    .url(postgreSQLContainer.getJdbcUrl())
                    .username(postgreSQLContainer.getUsername())
                    .password(postgreSQLContainer.getPassword())
                    .build();
        }
        return dataSource;
    }

    protected static JdbcTemplate getJdbcTemplate() {
        return new JdbcTemplate(getDataSource());
    }
}
