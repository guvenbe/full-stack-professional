package com.amigoscode.assistant.activity;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * The third consumer group on customer.events. Kafka keeps ONE log and tracks an offset per
 * group, so "assistant-service" reads every event independently of "notification-service":
 * neither group steals messages from the other (that only happens between members of the
 * SAME group, which split the partitions).
 */
@Component
public class ActivityEventListener {

    private final ActivityService activityService;

    public ActivityEventListener(ActivityService activityService) {
        this.activityService = activityService;
    }

    @KafkaListener(id = "assistant-activity-listener",
            topics = "${assistant.kafka.topic}",
            groupId = "assistant-service")
    public void onCustomerEvent(@Payload CustomerEvent event) {
        activityService.index(event);
    }
}
