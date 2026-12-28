package com.amigoscode;

import com.amigoscode.testsupport.SharedContainers;
import net.datafaker.Faker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

/**
 * Base class for full-application ("journey") tests: real Tomcat on a random
 * port, real PostgreSQL and Kafka from the shared Testcontainers.
 * <p>
 * Every subclass with the same configuration reuses ONE cached Spring context,
 * so the app boots only once for all of them.
 * <p>
 * Boot 4: the HTTP test client is no longer auto-configured by
 * {@code @SpringBootTest}, so we opt in with {@code @AutoConfigureRestTestClient}.
 * RestTestClient (new in Spring Framework 7) is the blocking, servlet-stack
 * sibling of WebTestClient: same fluent assertions, but no WebFlux/Reactor needed.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureRestTestClient
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = SharedContainers.POSTGRES;

    @ServiceConnection
    protected static final KafkaContainer KAFKA = SharedContainers.KAFKA;

    protected static final Faker FAKER = new Faker();

    @Autowired
    protected RestTestClient restTestClient;
}
