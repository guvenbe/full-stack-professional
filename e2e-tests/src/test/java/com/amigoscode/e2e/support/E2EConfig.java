package com.amigoscode.e2e.support;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Every knob of the harness in one place. Values come from system properties
 * (failsafe passes them from the pom, so {@code mvn verify -De2e.apps=container} works).
 */
public record E2EConfig(
        Path repoRoot,
        AppsMode appsMode,
        Path nodeDir,
        boolean headless,
        boolean seleniumContainer,
        Path outputDir
) {

    /** How the two Spring Boot apps are launched. */
    public enum AppsMode {
        /** {@code java -jar} child processes on the host (works without building images). */
        PROCESS,
        /** Docker containers built from the same jar on eclipse-temurin:25-jre (the "production artifact" ideal). */
        CONTAINER
    }

    public static final String SELENIUM_CONTAINER = "e2e.selenium.container";

    public static E2EConfig fromSystemProperties() {
        Path repoRoot = Path.of(System.getProperty("e2e.repo.root", "..")).toAbsolutePath().normalize();
        String node = System.getProperty("e2e.node.dir", "");
        return new E2EConfig(
                repoRoot,
                AppsMode.valueOf(System.getProperty("e2e.apps", "process").toUpperCase()),
                node.isBlank() ? null : Path.of(node),
                Boolean.parseBoolean(System.getProperty("e2e.headless", "true")),
                Boolean.parseBoolean(System.getProperty(SELENIUM_CONTAINER, "false")),
                Path.of(System.getProperty("e2e.output.dir", "target")).toAbsolutePath());
    }

    /**
     * The host name the BROWSER uses to reach the frontend and the APIs. A browser on this
     * machine uses localhost; a browser inside a Selenium container reaches the host through
     * Testcontainers' SSH tunnel at host.testcontainers.internal.
     */
    public String browserHost() {
        return seleniumContainer ? "host.testcontainers.internal" : "localhost";
    }

    public Path backendJar() {
        return findJar(repoRoot.resolve("backend/target"), "amigoscode-api");
    }

    public Path notificationJar() {
        return findJar(repoRoot.resolve("notification-service/target"), "notification-service");
    }

    public Path reactDir() {
        return repoRoot.resolve("frontend/react");
    }

    public Path logsDir() {
        return outputDir.resolve("e2e-logs");
    }

    /** The node executable: -De2e.node.dir wins, otherwise "node" from PATH. */
    public String nodeExecutable() {
        return nodeDir == null ? "node" : nodeDir.resolve("node").toString();
    }

    private static Path findJar(Path targetDir, String prefix) {
        try (var files = Files.list(targetDir)) {
            return files
                    .filter(p -> p.getFileName().toString().startsWith(prefix))
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> !p.getFileName().toString().endsWith("-plain.jar"))
                    .findFirst()
                    .orElseThrow();
        } catch (Exception e) {
            throw new IllegalStateException(
                    "No %s*.jar in %s. Build it first: (cd %s && mvn -B -DskipTests package), or use e2e-tests/run.sh"
                            .formatted(prefix, targetDir, targetDir.getParent()), e);
        }
    }
}
