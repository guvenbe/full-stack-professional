package com.amigoscode.outbox;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** The backoff formula is a pure function: no mocks, no clock, just numbers. */
class RetryBackoffTest {

    @Test
    void backoffDoublesUpToTheCapWithEqualJitter() {
        RetryBackoff backoff = new RetryBackoff(Duration.ofMillis(500), Duration.ofSeconds(60));

        // random = 0.999... -> the full base: 0.5s, 1s, 2s, 4s ... capped at 60s
        assertThat(backoff.delayAfter(1, 0.999_999)).isEqualTo(Duration.ofMillis(500));
        assertThat(backoff.delayAfter(2, 0.999_999)).isEqualTo(Duration.ofSeconds(1));
        assertThat(backoff.delayAfter(4, 0.999_999)).isEqualTo(Duration.ofSeconds(4));
        assertThat(backoff.delayAfter(8, 0.999_999)).isEqualTo(Duration.ofSeconds(60));   // 64s, capped
        assertThat(backoff.delayAfter(1_000, 0.999_999)).isEqualTo(Duration.ofSeconds(60));
        // random = 0 -> half the base: jitter never makes the wait shorter than that
        assertThat(backoff.delayAfter(1, 0.0)).isEqualTo(Duration.ofMillis(250));
        assertThat(backoff.delayAfter(1_000, 0.0)).isEqualTo(Duration.ofSeconds(30));
    }
}
