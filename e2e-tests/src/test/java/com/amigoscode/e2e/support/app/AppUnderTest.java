package com.amigoscode.e2e.support.app;

import com.amigoscode.e2e.support.E2EConfig.AppsMode;
import org.testcontainers.containers.Network;

import java.nio.file.Path;

/**
 * One deployable Spring Boot app as the tests see it: start it, ask where it lives, stop it.
 *
 * <p>The tests never know HOW the app runs. Today that is a {@code java -jar} child process
 * ({@link JarProcessApp}); with a free Docker disk it is a container built from the same jar
 * ({@link ContainerApp}). Swapping is one system property: {@code -De2e.apps=container}.
 * This is the Strategy pattern applied to test infrastructure.
 */
public interface AppUnderTest extends AutoCloseable {

    /** Starts the app and blocks until {@code /actuator/health} reports UP. */
    void start();

    /** Where a client on THIS machine (tests, local browser) reaches the app, e.g. {@code http://localhost:53122}. */
    String baseUrl();

    /** The port behind {@link #baseUrl()}. */
    int port();

    /** True if the app runs inside Docker and must reach infrastructure by network alias. */
    boolean runsInDockerNetwork();

    @Override
    void close();

    static AppUnderTest create(AppsMode mode, AppSpec spec, Network network, Path logsDir) {
        return switch (mode) {
            case PROCESS -> new JarProcessApp(spec, logsDir);
            case CONTAINER -> new ContainerApp(spec, network, logsDir);
        };
    }

    static boolean runsInDockerNetwork(AppsMode mode) {
        return mode == AppsMode.CONTAINER;
    }
}
