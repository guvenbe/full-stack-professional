package com.amigoscode.e2e.support;

import org.awaitility.core.ConditionTimeoutException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.awaitility.Awaitility.await;

/** Readiness polling: "wait until it answers", never "sleep 30 seconds and hope". */
public final class HttpWait {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    private HttpWait() {
    }

    /**
     * Polls {@code url} until it returns 200 (and contains {@code bodyMarker} if not null).
     * Fails fast if {@code stillAlive} turns false, e.g. the process crashed on startup:
     * no point waiting two minutes for a corpse.
     */
    public static void untilReady(String url, String bodyMarker, Duration timeout,
                                  BooleanSupplier stillAlive, Supplier<String> diagnostics) {
        try {
            await("readiness of " + url)
                    .atMost(timeout)
                    .pollInterval(Duration.ofMillis(500))
                    .ignoreExceptions()
                    .failFast("process exited before becoming ready", () -> !stillAlive.getAsBoolean())
                    .until(() -> {
                        var response = HTTP.send(
                                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        return response.statusCode() == 200
                                && (bodyMarker == null || response.body().contains(bodyMarker));
                    });
        } catch (ConditionTimeoutException | org.awaitility.core.TerminalFailureException e) {
            throw new IllegalStateException(e.getMessage() + "\n--- diagnostics ---\n" + diagnostics.get(), e);
        }
    }
}
