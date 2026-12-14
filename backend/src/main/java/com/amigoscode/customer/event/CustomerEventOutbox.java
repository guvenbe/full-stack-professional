package com.amigoscode.customer.event;

import com.amigoscode.outbox.OutboxMessage;
import com.amigoscode.outbox.OutboxRepository;
import com.amigoscode.outbox.OutboxTracing;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Transactional Outbox, write side: turns a {@link CustomerEvent} into an
 * outbox row. It runs inside the caller's transaction (the repository insert
 * uses Propagation.MANDATORY), so the event is stored if and only if the
 * customer change commits.
 * <p>
 * Uses Boot's auto-configured Jackson 3 {@link JsonMapper}: the same mapper
 * the {@code @JsonTest} contract test checks.
 * <p>
 * Observability: stores the current W3C traceparent with the row (so the relay can continue
 * the trace) and counts {@code customers.registered} - only after COMMIT, so a rolled-back
 * registration never shows up on the dashboard.
 */
@Component
public class CustomerEventOutbox {

    static final String AGGREGATE_TYPE = "Customer";

    private final OutboxRepository outboxRepository;
    private final JsonMapper jsonMapper;
    private final OutboxTracing outboxTracing;
    private final Counter customersRegistered;

    public CustomerEventOutbox(OutboxRepository outboxRepository, JsonMapper jsonMapper,
                               OutboxTracing outboxTracing, MeterRegistry meterRegistry) {
        this.outboxRepository = outboxRepository;
        this.jsonMapper = jsonMapper;
        this.outboxTracing = outboxTracing;
        this.customersRegistered = Counter.builder("customers.registered")
                .description("Customers whose registration committed")
                .register(meterRegistry);
    }

    public void append(CustomerEvent event) {
        outboxRepository.insert(new OutboxMessage(
                event.eventId(),
                AGGREGATE_TYPE,
                String.valueOf(event.customerId()),   // becomes the Kafka record key
                event.type().name(),
                jsonMapper.writeValueAsString(event), // Jackson 3: unchecked JacksonException
                outboxTracing.currentTraceParent()    // null if no trace is active
        ));
        if (event.type() == CustomerEventType.CUSTOMER_REGISTERED) {
            countAfterCommit();
        }
    }

    private void countAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    customersRegistered.increment();
                }
            });
        } else {
            customersRegistered.increment();   // no transaction (unit tests)
        }
    }
}
