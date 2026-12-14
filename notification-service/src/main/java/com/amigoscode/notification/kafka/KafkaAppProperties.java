package com.amigoscode.notification.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Binds {@code app.kafka.*} from application.yml.
 */
@ConfigurationProperties(prefix = "app.kafka")
public record KafkaAppProperties(Topic topic, Retry retry) {

    public record Topic(String customerEvents, int partitions) {
        public String customerEventsDlt() {
            return customerEvents + ".DLT";
        }
    }

    /**
     * Exponential backoff: initialInterval, x multiplier each attempt, capped at maxInterval,
     * at most maxRetries redeliveries (so maxRetries + 1 attempts in total).
     */
    public record Retry(Duration initialInterval, double multiplier, Duration maxInterval, int maxRetries) {
    }
}
