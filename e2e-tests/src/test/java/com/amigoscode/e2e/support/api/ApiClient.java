package com.amigoscode.e2e.support.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.stream.StreamSupport;

/**
 * A tiny black-box HTTP client for the two public APIs. Used to ARRANGE state quickly
 * (register a customer without clicking through a form) and to assert the event chain
 * directly. Plain {@link HttpClient}: the tests depend on the HTTP contract, not on app classes.
 */
public final class ApiClient {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String backendUrl;
    private final String notificationUrl;

    public ApiClient(String backendUrl, String notificationUrl) {
        this.backendUrl = backendUrl;
        this.notificationUrl = notificationUrl;
    }

    /** POST /api/v1/customers; returns the JWT the backend hands back in the Authorization header. */
    public String register(TestCustomer customer) {
        var response = send(post(backendUrl + "/api/v1/customers", Map.of(
                "name", customer.name(),
                "email", customer.email(),
                "password", customer.password(),
                "age", customer.age(),
                "gender", customer.gender()), null));
        expectStatus(response, 200);
        return response.headers().firstValue("Authorization").orElseThrow();
    }

    public String login(String email, String password) {
        var response = send(post(backendUrl + "/api/v1/auth/login",
                Map.of("username", email, "password", password), null));
        expectStatus(response, 200);
        return response.headers().firstValue("Authorization").orElseThrow();
    }

    /** Looks the customer up by email in GET /api/v1/customers and returns its id. */
    public long customerId(String token, String email) {
        JsonNode customers = getJson(backendUrl + "/api/v1/customers", token);
        return StreamSupport.stream(customers.spliterator(), false)
                .filter(c -> email.equals(c.get("email").asString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no customer with email " + email))
                .get("id").asLong();
    }

    public void updateName(String token, long customerId, TestCustomer customer, String newName) {
        var request = HttpRequest.newBuilder(URI.create(backendUrl + "/api/v1/customers/" + customerId))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                        "name", newName, "email", customer.email(), "age", customer.age()))))
                .build();
        expectStatus(send(request), 200);
    }

    public void delete(String token, long customerId) {
        var request = HttpRequest.newBuilder(URI.create(backendUrl + "/api/v1/customers/" + customerId))
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build();
        expectStatus(send(request), 200);
    }

    /** GET /api/v1/notifications/customers/{id} on the notification-service (same JWT!). */
    public JsonNode notificationsFor(String token, long customerId) {
        return getJson(notificationUrl + "/api/v1/notifications/customers/" + customerId, token);
    }

    public int notificationsStatusWithoutToken() {
        return send(HttpRequest.newBuilder(URI.create(notificationUrl + "/api/v1/notifications")).GET().build())
                .statusCode();
    }

    private JsonNode getJson(String url, String token) {
        var response = send(HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build());
        expectStatus(response, 200);
        return JSON.readTree(response.body());
    }

    private static HttpRequest post(String url, Map<String, ?> body, String token) {
        var builder = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return builder.build();
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void expectStatus(HttpResponse<String> response, int expected) {
        if (response.statusCode() != expected) {
            throw new AssertionError("%s %s -> %d (expected %d): %s".formatted(
                    response.request().method(), response.request().uri(),
                    response.statusCode(), expected, response.body()));
        }
    }
}
