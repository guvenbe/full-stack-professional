package com.amigoscode.e2e.api;

import com.amigoscode.e2e.support.E2ETest;
import com.amigoscode.e2e.support.FullStack;
import com.amigoscode.e2e.support.api.ApiClient;
import com.amigoscode.e2e.support.api.TestCustomer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * API-level E2E: no browser, just the two public HTTP APIs, so it asserts the asynchronous
 * chain precisely: REST → customer + outbox row (one transaction) → relay → Kafka
 * {@code customer.events} → notification-service consumer → its own DB → its REST API,
 * secured with the SAME JWT the backend issued.
 */
@E2ETest
@DisplayName("Customer event chain (API)")
class CustomerEventChainApiE2E {

    private ApiClient api;

    @BeforeEach
    void setUp(FullStack stack) {
        api = new ApiClient(stack.backendUrl(), stack.notificationUrl());
    }

    @Test
    @DisplayName("register → update → delete produce WELCOME, PROFILE_UPDATED, GOODBYE notifications")
    void lifecycleEventsReachTheNotificationService() {
        var customer = TestCustomer.random();
        String token = api.register(customer);
        long id = api.customerId(token, customer.email());

        // Awaitility: poll every 250 ms, pass as soon as the assertion holds, fail after 30 s
        await("WELCOME notification for customer " + id)
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(250))
                .untilAsserted(() -> {
                    JsonNode notifications = api.notificationsFor(token, id);
                    assertThat(types(notifications)).containsExactly("WELCOME");
                    assertThat(notifications.get(0).get("recipientEmail").asString()).isEqualTo(customer.email());
                    assertThat(notifications.get(0).get("subject").asString()).contains(customer.name());
                });

        api.updateName(token, id, customer, "Renamed");
        await("PROFILE_UPDATED notification")
                .atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(types(api.notificationsFor(token, id)))
                        .containsExactlyInAnyOrder("WELCOME", "PROFILE_UPDATED"));

        // the JWT stays valid after the customer is gone: tokens are stateless
        api.delete(token, id);
        await("GOODBYE notification")
                .atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(types(api.notificationsFor(token, id)))
                        .containsExactlyInAnyOrder("WELCOME", "PROFILE_UPDATED", "GOODBYE"));
    }

    @Test
    @DisplayName("the notification API rejects requests without a JWT")
    void notificationApiRequiresAToken() {
        assertThat(api.notificationsStatusWithoutToken()).isEqualTo(401);
    }

    private static List<String> types(JsonNode notifications) {
        return StreamSupport.stream(notifications.spliterator(), false)
                .map(n -> n.get("type").asString())
                .toList();
    }
}
