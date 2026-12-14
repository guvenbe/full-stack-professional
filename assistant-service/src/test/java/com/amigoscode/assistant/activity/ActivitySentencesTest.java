package com.amigoscode.assistant.activity;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActivitySentencesTest {

    private static CustomerEvent event(CustomerEventType type, String name, String email) {
        return new CustomerEvent(UUID.randomUUID(), type, 7L, name, email, Instant.parse("2026-12-13T10:15:30Z"));
    }

    @Test
    void registeredReadsLikeASignUp() {
        assertThat(ActivitySentences.describe(event(CustomerEventType.CUSTOMER_REGISTERED, "Jamila", "jamila@amigoscode.com")))
                .isEqualTo("Jamila (jamila@amigoscode.com) signed up and joined as a new customer on "
                        + "Sunday 13 December 2026. A new account was registered.");
    }

    @Test
    void deletedUsesTheWordsPeopleSearchWith() {
        assertThat(ActivitySentences.describe(event(CustomerEventType.CUSTOMER_DELETED, "Ali", "ali@x.com")))
                .contains("closed their account and left").contains("deleted");
    }

    @Test
    void updatedAndMissingNameOrEmail() {
        assertThat(ActivitySentences.describe(event(CustomerEventType.CUSTOMER_UPDATED, null, null)))
                .startsWith("Customer #7 updated their profile details");
        assertThat(ActivitySentences.describe(event(CustomerEventType.CUSTOMER_UPDATED, "Bo", "")))
                .startsWith("Bo updated");
    }

    @Test
    void incompleteEventsAreRejectedAtDeserialization() {
        assertThatThrownBy(() -> new CustomerEvent(null, CustomerEventType.CUSTOMER_DELETED, 1L, "a", "b", null))
                .isInstanceOf(NullPointerException.class);
    }
}
