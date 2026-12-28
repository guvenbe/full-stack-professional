package com.amigoscode.e2e.support.app;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.OutputFrame;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

/**
 * Runs the SAME fat jar inside a container on eclipse-temurin:25-jre, on the shared network.
 * This is the closer-to-production variant: real image, real container networking, env-only
 * configuration. Enable with {@code -De2e.apps=container} (needs Docker disk space for the image).
 *
 * <p>An alternative with even more fidelity: build the image with Jib exactly as CD does
 * ({@code mvn jib:dockerBuild}) and use {@code new GenericContainer<>("amigoscode/api:e2e")}.
 */
public final class ContainerApp implements AppUnderTest {

    private static final int CONTAINER_PORT = 8080;

    private final AppSpec spec;
    private final GenericContainer<?> container;

    @SuppressWarnings("resource")
    ContainerApp(AppSpec spec, Network network, Path logsDir) {
        this.spec = spec;
        Path logFile = logsDir.resolve(spec.name() + ".log");
        var image = new ImageFromDockerfile("amigoscode-e2e/" + spec.name(), true) // true = delete image afterwards
                .withFileFromPath("app.jar", spec.jar())
                .withDockerfileFromBuilder(dockerfile -> dockerfile
                        .from("eclipse-temurin:25-jre")
                        .workDir("/app")
                        .copy("app.jar", "/app/app.jar")
                        .expose(CONTAINER_PORT)
                        .entryPoint("java", "-jar", "/app/app.jar")
                        .build());
        this.container = new GenericContainer<>(image)
                .withNetwork(network)
                .withNetworkAliases(spec.name())
                .withEnv(spec.env())
                .withEnv("SERVER_PORT", String.valueOf(CONTAINER_PORT))
                .withExposedPorts(CONTAINER_PORT)
                .withLogConsumer(frame -> append(logFile, frame))
                .waitingFor(Wait.forHttp(AppSpec.HEALTH_PATH)
                        .forStatusCode(200)
                        .forResponsePredicate(body -> body.contains("\"UP\""))
                        .withStartupTimeout(Duration.ofMinutes(3)));
    }

    @Override
    public void start() {
        container.start();
    }

    @Override
    public String baseUrl() {
        return "http://" + container.getHost() + ":" + port();
    }

    @Override
    public int port() {
        return container.getMappedPort(CONTAINER_PORT);
    }

    @Override
    public boolean runsInDockerNetwork() {
        return true;
    }

    @Override
    public void close() {
        container.stop();
    }

    private static void append(Path logFile, OutputFrame frame) {
        try {
            Files.createDirectories(logFile.getParent());
            Files.writeString(logFile, frame.getUtf8String(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public String toString() {
        return spec.name() + " (container, " + baseUrl() + ")";
    }
}
