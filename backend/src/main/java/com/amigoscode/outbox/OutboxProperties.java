package com.amigoscode.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Type-safe binding of {@code app.outbox.*} (a record works as constructor binding). */
@ConfigurationProperties("app.outbox")
public record OutboxProperties(
        @DefaultValue("100") int batchSize,
        @DefaultValue("10s") Duration sendTimeout,
        @DefaultValue("7d") Duration retention,
        @DefaultValue Relay relay
) {

    /**
     * {@code app.outbox.relay.*}. There is deliberately no "max attempts": a row is retried
     * until Kafka takes it. A long outage only makes the retries rarer (capped backoff).
     *
     * @param enabled        also read by {@code @ConditionalOnBooleanProperty} on the relay beans
     * @param initialBackoff wait after the first failed send; doubles with every further failure
     * @param maxBackoff     the doubling stops here, so during a long outage a row is still tried
     *                       about once per max-backoff, and recovery is noticed within that time
     */
    public record Relay(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("500ms") Duration initialBackoff,
            @DefaultValue("60s") Duration maxBackoff
    ) {
    }
}
