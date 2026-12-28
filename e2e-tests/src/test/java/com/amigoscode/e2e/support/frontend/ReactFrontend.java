package com.amigoscode.e2e.support.frontend;

import com.amigoscode.e2e.support.E2EConfig;
import com.amigoscode.e2e.support.HttpWait;
import com.amigoscode.e2e.support.ProcessLogs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The React app as a user gets it: a production Vite build (not the dev server) served by
 * {@code vite preview}. Vite inlines {@code import.meta.env.VITE_*} at BUILD time, so we build
 * after the APIs are up and their ports are known, with those URLs baked in.
 */
public final class ReactFrontend implements AutoCloseable {

    private final E2EConfig config;
    private final int port;
    private final Path distDir;
    private Process preview;

    public ReactFrontend(E2EConfig config, int port) {
        this.config = config;
        this.port = port;
        this.distDir = config.outputDir().resolve("react-dist");
    }

    public void start(String apiBaseUrl, String notificationApiBaseUrl) {
        if (!Files.isDirectory(config.reactDir().resolve("node_modules"))) {
            throw new IllegalStateException("Run `npm ci` in " + config.reactDir() + " first (or use e2e-tests/run.sh)");
        }
        build(apiBaseUrl, notificationApiBaseUrl);
        serve();
    }

    /** {@code vite build} into target/react-dist; the repo's own dist/ is left alone. */
    private void build(String apiBaseUrl, String notificationApiBaseUrl) {
        Path log = config.logsDir().resolve("react-build.log");
        Process build = node(List.of("build", "--outDir", distDir.toString(), "--emptyOutDir"),
                Map.of("VITE_API_BASE_URL", apiBaseUrl,
                        "VITE_NOTIFICATION_API_BASE_URL", notificationApiBaseUrl),
                log);
        try {
            if (!build.waitFor(3, TimeUnit.MINUTES) || build.exitValue() != 0) {
                build.destroyForcibly();
                throw new IllegalStateException("vite build failed:\n" + ProcessLogs.tail(log, 40));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** {@code vite preview}: a static server with SPA fallback, so deep links like /signup work. */
    private void serve() {
        Path log = config.logsDir().resolve("react-preview.log");
        preview = node(List.of("preview", "--outDir", distDir.toString(),
                        "--host", "127.0.0.1", "--port", String.valueOf(port), "--strictPort"),
                // a browser inside a Selenium container sends Host: host.testcontainers.internal,
                // which Vite's DNS-rebinding protection would reject otherwise
                Map.of("__VITE_ADDITIONAL_SERVER_ALLOWED_HOSTS", config.browserHost()),
                log);
        HttpWait.untilReady("http://127.0.0.1:" + port + "/", "<div id=\"root\">", Duration.ofSeconds(60),
                preview::isAlive, () -> ProcessLogs.tail(log, 40));
    }

    /** The URL the browser opens. */
    public String url() {
        return "http://" + config.browserHost() + ":" + port;
    }

    private Process node(List<String> viteArgs, Map<String, String> env, Path log) {
        var command = new java.util.ArrayList<String>();
        command.add(config.nodeExecutable());
        command.add(config.reactDir().resolve("node_modules/vite/bin/vite.js").toString());
        command.addAll(viteArgs);
        var builder = new ProcessBuilder(command)
                .directory(config.reactDir().toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        builder.environment().putAll(env);
        if (config.nodeDir() != null) {
            builder.environment().merge("PATH", config.nodeDir().toString(),
                    (old, dir) -> dir + java.io.File.pathSeparator + old);
        }
        try {
            Files.createDirectories(log.getParent());
            return builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not run node (" + config.nodeExecutable()
                    + "). Node 24 must be on PATH or passed as -De2e.node.dir", e);
        }
    }

    @Override
    public void close() {
        if (preview != null) {
            preview.destroy();
            try {
                preview.waitFor(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            preview.destroyForcibly();
        }
    }
}
