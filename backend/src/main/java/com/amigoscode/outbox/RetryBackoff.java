package com.amigoscode.outbox;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Capped exponential backoff with jitter: how long the relay waits before it retries a row
 * whose send just failed for the {@code failures}-th time.
 * <pre>
 *   base  = min(max, initial * 2^(failures - 1))     0.5s, 1s, 2s, 4s ... 32s, 60s, 60s ...
 *   delay = base * (0.5 + random / 2)                "equal jitter": between base/2 and base
 * </pre>
 * Why each part:
 * <ul>
 *   <li><b>exponential</b>: a blip is retried almost at once, a real outage is not hammered
 *       every 500ms for an hour;</li>
 *   <li><b>capped</b>: without a cap, failure 20 would wait ~3 days. With it, a row is still
 *       tried about once a minute, so recovery is noticed within {@code max};</li>
 *   <li><b>jitter</b>: rows that failed together would otherwise all retry in the same instant
 *       (a "thundering herd"), the moment the broker comes back.</li>
 * </ul>
 * A pure function (the random number is a parameter), so it is trivial to unit test.
 */
record RetryBackoff(Duration initial, Duration max) {

    static RetryBackoff from(OutboxProperties.Relay relay) {
        return new RetryBackoff(relay.initialBackoff(), relay.maxBackoff());
    }

    Duration delayAfter(int failures) {
        return delayAfter(failures, ThreadLocalRandom.current().nextDouble());
    }

    /** @param random a number in [0, 1) */
    Duration delayAfter(int failures, double random) {
        // min(..., 30): no point computing 2^1000 after a week-long outage, the cap wins anyway
        double base = Math.min(max.toMillis(),
                initial.toMillis() * Math.pow(2, Math.min(Math.max(failures - 1, 0), 30)));
        return Duration.ofMillis(Math.round(base * (0.5 + random / 2)));
    }
}
