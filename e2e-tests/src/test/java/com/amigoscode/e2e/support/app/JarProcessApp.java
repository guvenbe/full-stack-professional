package com.amigoscode.e2e.support.app;

import com.amigoscode.e2e.support.HttpWait;
import com.amigoscode.e2e.support.Ports;
import com.amigoscode.e2e.support.ProcessLogs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the fat jar as a child process: {@code java -jar app.jar} with env vars pointing at the
 * Testcontainers-mapped ports and a random free {@code SERVER_PORT}. Output goes to
 * {@code target/e2e-logs/<name>.log} so a failing test leaves evidence behind.
 */
public final class JarProcessApp implements AppUnderTest {

    private final AppSpec spec;
    private final Path logFile;
    private final int port = Ports.free();
    private Process process;

    JarProcessApp(AppSpec spec, Path logsDir) {
        this.spec = spec;
        this.logFile = logsDir.resolve(spec.name() + ".log");
    }

    @Override
    public void start() {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var builder = new ProcessBuilder(List.of(java, "-XX:TieredStopAtLevel=1", "-jar", spec.jar().toString()))
                .redirectErrorStream(true)
                .redirectOutput(logFile.toFile());
        builder.environment().putAll(spec.env());
        builder.environment().put("SERVER_PORT", String.valueOf(port));
        try {
            Files.createDirectories(logFile.getParent());
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start " + spec.name(), e);
        }
        HttpWait.untilReady(baseUrl() + AppSpec.HEALTH_PATH, "\"UP\"", Duration.ofMinutes(2),
                process::isAlive, () -> ProcessLogs.tail(logFile, 60));
    }

    @Override
    public String baseUrl() {
        return "http://localhost:" + port;
    }

    @Override
    public int port() {
        return port;
    }

    @Override
    public boolean runsInDockerNetwork() {
        return false;
    }

    @Override
    public void close() {
        if (process == null) {
            return;
        }
        process.destroy(); // SIGTERM: Spring shuts down gracefully
        try {
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    @Override
    public String toString() {
        return spec.name() + " (java -jar, " + baseUrl() + ")";
    }
}
