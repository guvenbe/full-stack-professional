package com.amigoscode.e2e.support;

import com.amigoscode.e2e.support.app.AppSpec;
import com.amigoscode.e2e.support.app.AppUnderTest;
import com.amigoscode.e2e.support.frontend.ReactFrontend;
import com.amigoscode.e2e.support.infra.Infrastructure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The whole system under test, started ONCE per test run and shared by every E2E class:
 *
 * <pre>
 *  Postgres 19 (customer + notification DBs) ─┐
 *  Kafka 4.4 (KRaft)                          ├─ Testcontainers, shared Network, tmpfs
 *                                             │
 *  backend  (java -jar | container) ──────────┤  writes customers + outbox, relay → customer.events
 *  notification-service (java -jar | container) consumes customer.events → notification DB
 *                                             │
 *  React production build (vite preview) ─────┘  VITE_* URLs baked in for the ports above
 *        ▲
 *  Playwright Chromium / Selenium Chrome (headless)
 * </pre>
 *
 * Start order matters: infra → apps (need infra) → frontend build (needs app URLs).
 * The frontend port is chosen first because the notification-service's CORS config needs it.
 */
public final class FullStack implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(FullStack.class);

    private final E2EConfig config;
    private Infrastructure infra;
    private AppUnderTest backend;
    private AppUnderTest notificationService;
    private ReactFrontend frontend;

    private FullStack(E2EConfig config) {
        this.config = config;
        try {
            boot();
        } catch (RuntimeException | Error e) {
            close(); // don't leak JVMs/containers when startup fails half way
            throw e;
        }
    }

    private void boot() {
        Instant started = Instant.now();

        // a fresh secret per run proves both services really share the configured key
        String jwtSecret = "e2e-" + UUID.randomUUID() + "-" + UUID.randomUUID();
        int frontendPort = Ports.free();
        String frontendOrigin = "http://" + config.browserHost() + ":" + frontendPort;

        if (config.seleniumContainer()) {
            // lets a browser in a container reach host ports via host.testcontainers.internal
            org.testcontainers.Testcontainers.exposeHostPorts(frontendPort);
        }

        infra = new Infrastructure(config.repoRoot()).start();
        log.info("Infrastructure up after {}", Duration.between(started, Instant.now()));

        boolean inDocker = AppUnderTest.runsInDockerNetwork(config.appsMode());
        String kafka = inDocker ? infra.kafkaBootstrapFromNetwork() : infra.kafkaBootstrapFromHost();

        backend = AppUnderTest.create(config.appsMode(), new AppSpec("backend", config.backendJar(), Map.of(
                "SPRING_DATASOURCE_URL", jdbc(inDocker, "customer"),
                "SPRING_DATASOURCE_USERNAME", Infrastructure.DB_USER,
                "SPRING_DATASOURCE_PASSWORD", Infrastructure.DB_PASSWORD,
                "KAFKA_BOOTSTRAP_SERVERS", kafka,
                "JWT_SECRET", jwtSecret)), infra.network(), config.logsDir());

        notificationService = AppUnderTest.create(config.appsMode(), new AppSpec("notification-service", config.notificationJar(), Map.of(
                "SPRING_DATASOURCE_URL", jdbc(inDocker, "notification"),
                "SPRING_DATASOURCE_USERNAME", Infrastructure.DB_USER,
                "SPRING_DATASOURCE_PASSWORD", Infrastructure.DB_PASSWORD,
                "KAFKA_BOOTSTRAP_SERVERS", kafka,
                "JWT_SECRET", jwtSecret,
                // the browser calls this API cross-origin from the frontend's random port
                "APP_CORS_ALLOWEDORIGINS_0", frontendOrigin)), infra.network(), config.logsDir());

        // independent of each other: boot both JVMs in parallel
        CompletableFuture.allOf(
                CompletableFuture.runAsync(backend::start),
                CompletableFuture.runAsync(notificationService::start)).join();
        log.info("Apps up after {}: {}, {}", Duration.between(started, Instant.now()), backend, notificationService);

        if (config.seleniumContainer()) {
            org.testcontainers.Testcontainers.exposeHostPorts(backend.port(), notificationService.port());
        }

        frontend = new ReactFrontend(config, frontendPort);
        frontend.start(browserUrl(backend), browserUrl(notificationService));
        log.info("Full stack ready after {}: frontend {}", Duration.between(started, Instant.now()), frontend.url());
    }

    public static FullStack start(E2EConfig config) {
        return new FullStack(config);
    }

    /** URL of the React app as the browser sees it. */
    public String frontendUrl() {
        return frontend.url();
    }

    /** Backend URL for API calls from the test JVM. */
    public String backendUrl() {
        return backend.baseUrl();
    }

    /** Notification-service URL for API calls from the test JVM. */
    public String notificationUrl() {
        return notificationService.baseUrl();
    }

    public E2EConfig config() {
        return config;
    }

    private String jdbc(boolean inDocker, String database) {
        return inDocker ? infra.jdbcUrlFromNetwork(database) : infra.jdbcUrlFromHost(database);
    }

    private String browserUrl(AppUnderTest app) {
        return "http://" + config.browserHost() + ":" + app.port();
    }

    @Override
    public void close() {
        // reverse start order; each step guarded so one failure doesn't leak the rest
        safely(frontend);
        safely(notificationService);
        safely(backend);
        safely(infra);
    }

    private static void safely(AutoCloseable closeable) {
        try {
            if (closeable != null) {
                closeable.close();
            }
        } catch (Exception e) {
            log.warn("Shutdown problem in {}", closeable, e);
        }
    }
}
