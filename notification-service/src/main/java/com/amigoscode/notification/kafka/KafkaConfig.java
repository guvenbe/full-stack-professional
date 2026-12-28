package com.amigoscode.notification.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import com.amigoscode.notification.notification.NotificationMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Kafka error handling.
 * <p>
 * Patterns: Retry with exponential backoff + Dead Letter Channel.
 * <ul>
 *   <li>The listener throws -> DefaultErrorHandler seeks back and redelivers the record with
 *       exponential backoff (offset NOT committed in between).</li>
 *   <li>After the last retry - or immediately for non-retryable failures such as a
 *       DeserializationException (poison pill) - the DeadLetterPublishingRecoverer publishes
 *       the record to {@code customer.events.DLT} and the offset is committed, so the partition
 *       is not blocked forever.</li>
 * </ul>
 * Boot's auto-configured listener container factory picks up the single
 * {@code CommonErrorHandler} bean automatically - no custom container factory needed.
 * <p>
 * Why no KafkaTransactionManager / exactly-once? Kafka transactions only make
 * "consume -> PRODUCE to Kafka -> commit offset" atomic. Our side effect is a DATABASE write,
 * which a Kafka transaction cannot include. So we use a plain DB transaction plus an
 * idempotent consumer (processed_event table): at-least-once delivery + dedup = effectively once.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Bean
    NewTopic customerEventsTopic(KafkaAppProperties props) {
        return TopicBuilder.name(props.topic().customerEvents())
                .partitions(props.topic().partitions())
                .replicas(1)
                .build();
    }

    /**
     * Same partition count as the source topic: by default the recoverer publishes to the
     * same partition number the failed record came from.
     */
    @Bean
    NewTopic customerEventsDltTopic(KafkaAppProperties props) {
        return TopicBuilder.name(props.topic().customerEventsDlt())
                .partitions(props.topic().partitions())
                .replicas(1)
                .build();
    }

    /**
     * Template used only for dead-lettering. A failed record's value is either
     * <ul>
     *   <li>{@code byte[]} - a poison pill: the ErrorHandlingDeserializer keeps the original
     *       raw bytes, which we forward untouched, or</li>
     *   <li>a {@code CustomerEvent} - parsed fine but processing failed: written back as JSON.</li>
     * </ul>
     * so the value serializer delegates by type.
     * <p>
     * We start from the config of Boot's auto-configured ProducerFactory, NOT from
     * {@code KafkaProperties.buildProducerProperties()}: only the former contains the bootstrap
     * servers resolved from {@code KafkaConnectionDetails} (e.g. a Testcontainers
     * {@code @ServiceConnection}); the latter would still say localhost:9092.
     */
    @Bean
    KafkaTemplate<String, Object> deadLetterKafkaTemplate(ProducerFactory<?, ?> bootProducerFactory) {
        Map<String, Object> config = new HashMap<>(bootProducerFactory.getConfigurationProperties());
        config.remove(ProducerConfig.TRANSACTIONAL_ID_CONFIG);

        JacksonJsonSerializer<Object> json = new JacksonJsonSerializer<>();
        json.setAddTypeInfo(false); // same contract as the producer: no type headers

        Map<Class<?>, Serializer<?>> byType = new LinkedHashMap<>();
        byType.put(byte[].class, new ByteArraySerializer());
        byType.put(Object.class, json);

        var producerFactory = new DefaultKafkaProducerFactory<String, Object>(
                config, new StringSerializer(), new DelegatingByTypeSerializer(byType, true));
        KafkaTemplate<String, Object> template = new KafkaTemplate<>(producerFactory);
        // our own template: Boot's spring.kafka.template.observation-enabled does not apply here.
        // With it, the DLT record carries the traceparent of the failed record's trace.
        template.setObservationEnabled(true);
        return template;
    }

    @Bean
    DeadLetterPublishingRecoverer deadLetterPublishingRecoverer(
            KafkaTemplate<String, Object> deadLetterKafkaTemplate, KafkaAppProperties props,
            NotificationMetrics metrics) {
        // explicit destination: <topic>.DLT, same partition as the original record
        return new DeadLetterPublishingRecoverer(deadLetterKafkaTemplate,
                (record, exception) -> {
                    log.error("Sending record key={} offset={} to {} because: {}",
                            record.key(), record.offset(), props.topic().customerEventsDlt(),
                            NestedExceptionUtils.getMostSpecificCause(exception).getMessage());
                    metrics.deadLettered();   // feeds the DeadLetterMessages alert
                    return new TopicPartition(props.topic().customerEventsDlt(), record.partition());
                });
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(DeadLetterPublishingRecoverer recoverer, KafkaAppProperties props) {
        KafkaAppProperties.Retry retry = props.retry();
        var backOff = new ExponentialBackOffWithMaxRetries(retry.maxRetries());
        backOff.setInitialInterval(retry.initialInterval().toMillis());
        backOff.setMultiplier(retry.multiplier());
        backOff.setMaxInterval(retry.maxInterval().toMillis());

        var errorHandler = new DefaultErrorHandler(recoverer, backOff);
        // Retrying cannot fix these - go straight to the DLT.
        // (DeserializationException, MessageConversionException, ... are already non-retryable by default.)
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class, NullPointerException.class);
        errorHandler.setRetryListeners((record, ex, deliveryAttempt) ->
                log.warn("Delivery attempt {} failed for key={} offset={}: {}",
                        deliveryAttempt, record.key(), record.offset(),
                        NestedExceptionUtils.getMostSpecificCause(ex).getMessage()));
        return errorHandler;
    }
}
