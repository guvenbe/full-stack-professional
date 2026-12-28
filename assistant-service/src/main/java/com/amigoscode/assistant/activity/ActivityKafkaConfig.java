package com.amigoscode.assistant.activity;

import com.amigoscode.assistant.config.AssistantProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Error handling for a DERIVED read model. notification-service dead-letters failed records
 * because each one is a notification someone should get. Our activity_event table is only an
 * index of events that live in Kafka anyway: if a record is unreadable we log it and move on,
 * and if we ever lose data we rebuild by resetting the group's offsets and replaying the topic.
 * So: two quick retries (for a DB hiccup), then log-and-skip. No DLT.
 */
@Configuration
public class ActivityKafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(ActivityKafkaConfig.class);

    /** Same definition as the other services: whoever starts first creates it, the rest no-op. */
    @Bean
    NewTopic customerEventsTopic(AssistantProperties props) {
        return TopicBuilder.name(props.kafka().topic()).partitions(props.kafka().partitions()).replicas(1).build();
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        var handler = new DefaultErrorHandler((record, ex) -> log.error(
                "Skipping record key={} partition={} offset={}: {}", record.key(), record.partition(),
                record.offset(), NestedExceptionUtils.getMostSpecificCause(ex).getMessage()),
                new FixedBackOff(500, 2));
        handler.addNotRetryableExceptions(IllegalArgumentException.class, NullPointerException.class);
        return handler;
    }
}
